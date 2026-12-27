package com.xue.xvmu;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * XVMU v2: the VMU Link UI as its OWN dedicated menu — a full
 * screen that fits the phone, not a panel pulled up from the
 * bottom of the main screen (Xue: bottom pull-ups get cut off).
 *
 * The contents are v1's link panel unchanged in behavior: live
 * link status, Host a link, NSD-discovered join rows + manual-IP
 * join, Unplug, Reset VMU. Discovery runs while this menu is in
 * the foreground (v1 ran it while its panel was open — same
 * bargain). The Android Back key returns to the VMU (no
 * in-screen Back button — Xue's rule).
 *
 * NSD identity matches XD exactly: service type
 * "_xdvmulink._tcp", name "XD VMU Link", port 52100.
 */
public class LinkActivity extends Activity {
    private static final String NSD_SERVICE_TYPE = "_xdvmulink._tcp";
    private static final String NSD_SERVICE_NAME = "XD VMU Link";
    private static final int LINK_PORT = 52100;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private TextView linkStatusLabel;
    private LinearLayout hostListBox;
    private EditText ipField;
    private Button hostButton;
    private Button unplugButton;

    // NSD state
    private NsdManager nsd;
    private WifiManager.MulticastLock multicastLock;
    private boolean discovering = false;
    private boolean registered = false;
    private NsdManager.RegistrationListener registrationListener;
    private NsdManager.DiscoveryListener discoveryListener;
    private final Map<String, String> foundHosts = new LinkedHashMap<>(); // name -> ip
    private boolean resolving = false;

    private final Runnable linkPoll = new Runnable() {
        @Override
        public void run() {
            refreshLinkStatus();
            ui.postDelayed(this, 500);
        }
    };

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setBackgroundColor(0xFF263238);
        return b;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        acquireMulticastLock();
        if (NativeVmu.linkState() == NativeVmu.LINK_IDLE)
            startDiscovery();
        refreshLinkStatus();
        ui.post(linkPoll);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(linkPoll);
        stopDiscoveryQuietly();
        releaseMulticastLock();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopDiscoveryQuietly();
        unregisterServiceQuietly();
        releaseMulticastLock();
        super.onDestroy();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("VMU Link");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        root.addView(title);

        linkStatusLabel = new TextView(this);
        linkStatusLabel.setTextColor(0xFFB0BEC5);
        linkStatusLabel.setTextSize(15);
        linkStatusLabel.setText("Not linked");
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(8);
        root.addView(linkStatusLabel, stLp);

        hostButton = makeButton("Host a link");
        hostButton.setOnClickListener(v -> hostLink());
        LinearLayout.LayoutParams full = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        full.topMargin = dp(10);
        root.addView(hostButton, full);

        TextView joinLabel = new TextView(this);
        joinLabel.setTextColor(Color.WHITE);
        joinLabel.setTextSize(15);
        joinLabel.setText("Join a host:");
        LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        jl.topMargin = dp(14);
        root.addView(joinLabel, jl);

        hostListBox = new LinearLayout(this);
        hostListBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(hostListBox);

        TextView searching = new TextView(this);
        searching.setTextColor(0xFF9E9E9E);
        searching.setTextSize(13);
        searching.setText("(hosts on your Wi-Fi show up here — or type an IP below)");
        root.addView(searching);

        LinearLayout ipRow = new LinearLayout(this);
        ipRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams ipLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ipLp.topMargin = dp(8);
        root.addView(ipRow, ipLp);
        ipField = new EditText(this);
        ipField.setHint("Host IP, e.g. 192.168.1.20");
        ipField.setTextColor(Color.WHITE);
        ipField.setHintTextColor(0xFF757575);
        ipField.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        ipField.setRawInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        ipField.setSingleLine(true);
        ipRow.addView(ipField, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button joinButton = makeButton("Join");
        joinButton.setOnClickListener(v -> {
            String ip = ipField.getText().toString().trim();
            if (ip.isEmpty()) {
                toast("Type the host's IP first");
                return;
            }
            joinLink(ip);
        });
        ipRow.addView(joinButton, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout linkActions = new LinearLayout(this);
        linkActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams laLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        laLp.topMargin = dp(12);
        root.addView(linkActions, laLp);
        unplugButton = makeButton("Unplug");
        unplugButton.setOnClickListener(v -> unplugLink());
        Button resetButton = makeButton("Reset VMU");
        resetButton.setOnClickListener(v -> {
            NativeVmu.linkReset();
            toast("VMU reset");
        });
        LinearLayout.LayoutParams half = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        half.rightMargin = dp(6);
        linkActions.addView(unplugButton, half);
        linkActions.addView(resetButton, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        TextView hint = new TextView(this);
        hint.setTextColor(0xFF9E9E9E);
        hint.setTextSize(13);
        hint.setText("Back returns to the VMU. The link stays up while you play.");
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(14);
        root.addView(hint, hLp);

        setContentView(root);
    }

    private void refreshLinkStatus() {
        if (linkStatusLabel == null)
            return;
        int st = NativeVmu.linkState();
        linkStatusLabel.setText(NativeVmu.linkStatus());
        boolean session = st != NativeVmu.LINK_IDLE;
        unplugButton.setEnabled(session);
        hostButton.setEnabled(!session);
    }

    private void hostLink() {
        stopDiscoveryQuietly();
        String err = NativeVmu.linkHostWifi();
        if (!err.isEmpty()) {
            toast(err);
            startDiscovery();
            return;
        }
        registerService();
        refreshLinkStatus();
    }

    private void joinLink(String ip) {
        stopDiscoveryQuietly();
        unregisterServiceQuietly();
        String err = NativeVmu.linkJoinWifi(ip);
        if (!err.isEmpty()) {
            toast(err);
            startDiscovery();
            return;
        }
        refreshLinkStatus();
    }

    private void unplugLink() {
        NativeVmu.linkStop();
        unregisterServiceQuietly();
        startDiscovery();
        refreshLinkStatus();
    }

    // ------------------------------------------------------------------
    // NSD: advertise when hosting, discover when looking to join.
    // Same service type and name XD uses. (Moved from v1's
    // MainActivity unchanged.)
    // ------------------------------------------------------------------
    private void registerService() {
        if (registered || nsd == null)
            return;
        try {
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName(NSD_SERVICE_NAME);
            info.setServiceType(NSD_SERVICE_TYPE);
            info.setPort(LINK_PORT);
            registrationListener = new NsdManager.RegistrationListener() {
                @Override public void onServiceRegistered(NsdServiceInfo i) { registered = true; }
                @Override public void onRegistrationFailed(NsdServiceInfo i, int e) { registered = false; }
                @Override public void onServiceUnregistered(NsdServiceInfo i) { registered = false; }
                @Override public void onUnregistrationFailed(NsdServiceInfo i, int e) { }
            };
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener);
        } catch (Throwable t) {
            // Discovery/registration is a convenience; manual IP
            // join still works without it.
        }
    }

    private void unregisterServiceQuietly() {
        if (!registered || nsd == null || registrationListener == null)
            return;
        try {
            nsd.unregisterService(registrationListener);
        } catch (Throwable ignored) {
        }
        registered = false;
    }

    private void startDiscovery() {
        if (discovering || nsd == null)
            return;
        try {
            discoveryListener = new NsdManager.DiscoveryListener() {
                @Override
                public void onServiceFound(NsdServiceInfo info) {
                    if (!NSD_SERVICE_TYPE.equals(info.getServiceType()))
                        return;
                    resolveNext(info);
                }

                @Override
                public void onServiceLost(NsdServiceInfo info) {
                    ui.post(() -> {
                        foundHosts.remove(info.getServiceName());
                        rebuildHostList();
                    });
                }

                @Override public void onDiscoveryStarted(String type) { discovering = true; }
                @Override public void onDiscoveryStopped(String type) { discovering = false; }
                @Override public void onStartDiscoveryFailed(String type, int e) { discovering = false; }
                @Override public void onStopDiscoveryFailed(String type, int e) { discovering = false; }
            };
            nsd.discoverServices(NSD_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Throwable t) {
            discovering = false;
        }
    }

    private void stopDiscoveryQuietly() {
        if (!discovering || nsd == null || discoveryListener == null)
            return;
        try {
            nsd.stopServiceDiscovery(discoveryListener);
        } catch (Throwable ignored) {
        }
        discovering = false;
    }

    /** NsdManager only allows one resolve at a time on older APIs;
     * chain them simply and drop failures. */
    private void resolveNext(final NsdServiceInfo info) {
        if (resolving)
            return;
        resolving = true;
        try {
            nsd.resolveService(info, new NsdManager.ResolveListener() {
                @Override
                public void onServiceResolved(NsdServiceInfo resolved) {
                    resolving = false;
                    if (resolved.getHost() != null) {
                        final String name = resolved.getServiceName();
                        final String ip = resolved.getHost().getHostAddress();
                        ui.post(() -> {
                            foundHosts.put(name, ip);
                            rebuildHostList();
                        });
                    }
                }

                @Override
                public void onResolveFailed(NsdServiceInfo i, int e) {
                    resolving = false;
                }
            });
        } catch (Throwable t) {
            resolving = false;
        }
    }

    private void rebuildHostList() {
        hostListBox.removeAllViews();
        for (final Map.Entry<String, String> e : foundHosts.entrySet()) {
            Button row = makeButton(e.getKey() + "  —  " + e.getValue());
            row.setOnClickListener(v -> joinLink(e.getValue()));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(4);
            hostListBox.addView(row, lp);
        }
    }

    private void acquireMulticastLock() {
        try {
            if (multicastLock == null) {
                WifiManager wm = (WifiManager) getApplicationContext()
                        .getSystemService(Context.WIFI_SERVICE);
                if (wm == null)
                    return;
                multicastLock = wm.createMulticastLock("xvmu-nsd");
                multicastLock.setReferenceCounted(false);
            }
            if (!multicastLock.isHeld())
                multicastLock.acquire();
        } catch (Throwable ignored) {
        }
    }

    private void releaseMulticastLock() {
        try {
            if (multicastLock != null && multicastLock.isHeld())
                multicastLock.release();
        } catch (Throwable ignored) {
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
