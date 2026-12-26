package com.xue.xvmu;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * XVMU in-app update check, following the pattern of XD's checker
 * (itself modeled on XW/XC's).
 *
 * Xue's standing rule (2026-12-25): every build carries an update
 * check against its GitHub repo BEFORE it is published there. Once
 * per process, shortly after launch, this quietly asks GitHub for
 * the latest release of TheXeffect/vmu, compares its version
 * against the installed build, and — only when the release is
 * strictly newer — shows ONE prompt: "there's an update, do you
 * want to download?" with Download / Later. "Later" (or dismissing
 * the prompt) remembers that version and never nags for it again;
 * a still-newer release may prompt again.
 *
 * XVMU's public version line is dotted from the start
 * (versionName "1.0"), so the primary comparison is the dotted one:
 * the release tag parsed as a dotted version ("1.0", "v1.0",
 * "1.1", "1.0.1" — one optional leading "v", then
 * digits.digits[.digits...]) against the installed dotted
 * versionName, component-wise with missing components counting as
 * 0. Build-number tags ("v2", "29") are also understood, compared
 * against a build number parsed from the installed versionName —
 * the "1.0" line carries none, so build-number releases simply
 * never prompt here. A dismissed dotted release is remembered as
 * "d:1.0" (build-number: "b:29"); a later release of the same kind
 * prompts again only when strictly newer than the remembered one,
 * and a release of the other kind always gets its one prompt.
 *
 * Everything about the check is fail-silent by design: offline, the
 * repo or release not existing yet (true today — TheXeffect/vmu
 * has not been created), an unparsable tag, a missing APK asset,
 * or any other error leaves the app behaving exactly as it did
 * before this checker existed. No spinners, no error UI.
 */
public final class UpdateChecker {
    private static final String TAG = "XVMU-UpdateCheck";
    private static final String LATEST_RELEASE_URL =
            "https://api.github.com/repos/TheXeffect/vmu/releases/latest";
    private static final String PREFS_NAME = "update_checker";
    private static final String KEY_DISMISSED_VERSION = "dismissed_version";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 10_000;

    // One check per process is enough.
    private static final java.util.concurrent.atomic.AtomicBoolean checkStarted =
            new java.util.concurrent.atomic.AtomicBoolean();

    private UpdateChecker() {
    }

    public static void checkForUpdate(final Activity activity) {
        if (!checkStarted.compareAndSet(false, true))
            return;
        final Context appContext = activity.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String[] update = fetchLatestRelease(appContext);
                    if (update == null)
                        return;
                    final String versionLabel = update[0];
                    final String downloadUrl = update[1];
                    final String releaseKey = update[2];
                    SharedPreferences prefs = appContext.getSharedPreferences(
                            PREFS_NAME, Context.MODE_PRIVATE);
                    String dismissed = prefs.getString(KEY_DISMISSED_VERSION, null);
                    if (dismissed != null && dismissedCovers(dismissed, releaseKey))
                        return;
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!activity.isFinishing() && !activity.isDestroyed())
                                showUpdatePrompt(activity, versionLabel,
                                        downloadUrl, releaseKey);
                        }
                    });
                } catch (Throwable t) {
                    // Silent by design — see the class doc.
                    Log.i(TAG, "check skipped: " + t.getMessage());
                }
            }
        }, "XVMU-UpdateCheck").start();
    }

    /**
     * Returns {version label, APK download URL, release kind key}
     * when the latest release is newer than the installed build,
     * else null. The comparison is ReleaseVersion.isNewerThan —
     * see the class doc for the exact rules.
     */
    private static String[] fetchLatestRelease(Context context) throws Exception {
        Integer installed = installedBuildNumber(context);
        int[] installedDotted = installedDottedVersion(context);
        if (installed == null && installedDotted == null)
            return null;
        HttpURLConnection connection =
                (HttpURLConnection) new URL(LATEST_RELEASE_URL).openConnection();
        try {
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            connection.setRequestProperty("User-Agent", "XVMU-UpdateCheck");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK)
                return null;
            StringBuilder body = new StringBuilder();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), "UTF-8"));
            try {
                String line;
                while ((line = reader.readLine()) != null)
                    body.append(line);
            } finally {
                reader.close();
            }
            JSONObject json = new JSONObject(body.toString());
            String tag = json.optString("tag_name", "");
            ReleaseVersion release = ReleaseVersion.parse(tag);
            if (release == null || !release.isNewerThan(installed, installedDotted))
                return null;
            JSONArray assets = json.optJSONArray("assets");
            if (assets == null)
                return null;
            String fallbackUrl = null;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null)
                    continue;
                String name = asset.optString("name", "");
                String url = asset.optString("browser_download_url", "");
                if (url.isEmpty() || !name.toLowerCase().endsWith(".apk"))
                    continue;
                if (name.startsWith("XVMU"))
                    return new String[] { tag, url, release.key() };
                if (fallbackUrl == null)
                    fallbackUrl = url;
            }
            return fallbackUrl != null
                    ? new String[] { tag, fallbackUrl, release.key() } : null;
        } finally {
            connection.disconnect();
        }
    }

    /** Installed build number: the number after the last "v" that
     * is followed by digits in versionName, falling back to
     * versionCode. The dotted "1.0" line yields null here. */
    private static Integer installedBuildNumber(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            Integer fromName = parseBuildNumber(info.versionName);
            if (fromName != null)
                return fromName;
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Extracts a build number from a version string: the number
     * after the LAST "v" that is followed by digits ("v28" -> 28);
     * a bare all-digit string is itself. Anything else yields null.
     */
    static Integer parseBuildNumber(String raw) {
        if (raw == null)
            return null;
        String s = raw.trim();
        if (s.matches("\\d+"))
            return Integer.valueOf(s);
        Matcher m = Pattern.compile("v(\\d+)").matcher(s);
        Integer found = null;
        while (m.find())
            found = Integer.valueOf(m.group(1));
        return found;
    }

    /** Installed dotted public version: the versionName parsed as
     * a dotted version ("1.0" -> [1, 0]); null when it has none. */
    private static int[] installedDottedVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return parseDottedVersion(info.versionName);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Parses a dotted public version: one optional leading "v"/"V",
     * then digits.digits[.digits...] ("1.0" -> [1, 0], "v1.0.1" ->
     * [1, 0, 1]). A bare single number ("28") is NOT dotted — it
     * is a build number — and anything else yields null.
     */
    static int[] parseDottedVersion(String raw) {
        if (raw == null)
            return null;
        String s = raw.trim();
        if (s.startsWith("v") || s.startsWith("V"))
            s = s.substring(1);
        if (!s.matches("\\d+\\.\\d+(\\.\\d+)*"))
            return null;
        String[] parts = s.split("\\.");
        int[] out = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++)
                out[i] = Integer.parseInt(parts[i]);
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    /** Component-wise dotted comparison; missing components are 0. */
    static int compareDotted(int[] a, int[] b) {
        int n = Math.max(a.length, b.length);
        for (int i = 0; i < n; i++) {
            int x = i < a.length ? a[i] : 0;
            int y = i < b.length ? b[i] : 0;
            if (x != y)
                return x < y ? -1 : 1;
        }
        return 0;
    }

    private static String joinDotted(int[] v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (i > 0)
                sb.append('.');
            sb.append(v[i]);
        }
        return sb.toString();
    }

    /**
     * A release tag read both ways: its dotted public version (if
     * it has one) and its build number (if it has one). The rules
     * in the class doc live in isNewerThan; key() is the identity
     * the dismissal memory compares.
     */
    static final class ReleaseVersion {
        final int[] dotted;   // null unless the tag is a dotted version
        final Integer build;  // null unless the tag carries a vNN/number

        private ReleaseVersion(int[] dotted, Integer build) {
            this.dotted = dotted;
            this.build = build;
        }

        static ReleaseVersion parse(String tag) {
            int[] dotted = parseDottedVersion(tag);
            Integer build = parseBuildNumber(tag);
            if (dotted == null && build == null)
                return null;
            return new ReleaseVersion(dotted, build);
        }

        boolean isNewerThan(Integer installedBuild, int[] installedDotted) {
            if (dotted != null) {
                // Both sides dotted: the dotted comparison alone
                // decides. Only this side dotted: the installed
                // build predates public versioning, so any dotted
                // public release is newer.
                return installedDotted == null
                        || compareDotted(dotted, installedDotted) > 0;
            }
            return build != null && installedBuild != null
                    && build > installedBuild;
        }

        /** "d:1.0" for a dotted release, "b:29" for a build-number one. */
        String key() {
            return dotted != null ? "d:" + joinDotted(dotted) : "b:" + build;
        }
    }

    /**
     * True when the remembered dismissal already covers this
     * release: same kind (dotted vs build-number) and the
     * remembered one is the same or newer. Different kinds never
     * cover each other (see the class doc).
     */
    private static boolean dismissedCovers(String dismissedStored, String candidateKey) {
        String dismissedKey = dismissedStored;
        if (!dismissedKey.startsWith("d:") && !dismissedKey.startsWith("b:")) {
            Integer b = parseBuildNumber(dismissedKey);
            if (b == null)
                return false;
            dismissedKey = "b:" + b;
        }
        if (dismissedKey.charAt(0) != candidateKey.charAt(0))
            return false;
        if (dismissedKey.startsWith("d:")) {
            int[] d = parseDottedVersion(dismissedKey.substring(2));
            int[] c = parseDottedVersion(candidateKey.substring(2));
            return d != null && c != null && compareDotted(d, c) >= 0;
        }
        try {
            return Integer.parseInt(dismissedKey.substring(2))
                    >= Integer.parseInt(candidateKey.substring(2));
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static void showUpdatePrompt(final Activity activity,
            final String versionLabel, final String downloadUrl,
            final String releaseKey) {
        new AlertDialog.Builder(activity)
                .setTitle("Update available: " + versionLabel)
                .setMessage("There's an update — do you want to download?")
                .setPositiveButton("Download", (dialog, which) -> {
                    try {
                        activity.startActivity(
                                new Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)));
                    } catch (Throwable t) {
                        // No browser / handler: stay silent rather
                        // than crash over an optional prompt.
                        Log.i(TAG, "could not open download: " + t.getMessage());
                    }
                })
                .setNegativeButton("Later", (dialog, which) ->
                        rememberDismissed(activity, releaseKey))
                .setOnCancelListener(dialog -> rememberDismissed(activity, releaseKey))
                .show();
    }

    private static void rememberDismissed(Context context, String releaseKey) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_DISMISSED_VERSION, releaseKey)
                .apply();
    }
}
