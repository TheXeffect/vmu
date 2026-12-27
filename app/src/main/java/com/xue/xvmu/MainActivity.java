package com.xue.xvmu;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * XVMU — a standalone VMU in an app.
 *
 * v2 layout (Xue's spec, 2026-12-25): the VMU screen display sits
 * at the top; directly under it, the action group — Load VMU,
 * Save, VMU Link, VMU Screen — with the Pause pill centered
 * underneath the Save button (v4: relabeled from "Sleep" — it
 * drives the VMU sleep bit, which pauses the VMU; its v1 color,
 * only the shape changed in v2); the D-pad and A/B sit at the
 * very BOTTOM of the screen where the thumbs rest. D-pad
 * buttons are white; A and B are white too as of v4 (Xue: the
 * v2/v3 colors — A red, B yellow then blue — looked weird).
 *
 * The screen itself is XD's VMU screen pipeline (see
 * VmuGlRenderer / FxPipeline / FxSettings): GL scaling filters,
 * shader patterns, scale modes, color correction and LCD
 * ghosting, tuned in the dedicated VMU Screen menu. VMU Link
 * likewise opens its own dedicated menu (LinkActivity) — no
 * bottom pull-up panels anywhere (Xue: they get cut off on the
 * phone).
 *
 * The VMU itself is libevmu (XD's vendored core); the link is
 * XD's vmu_link transport, so this app and XD speak the same
 * protocol.
 */
public class MainActivity extends Activity {
    private static final String PREFS = "xvmu";
    private static final String KEY_IMAGE_PATH = "image_path";
    private static final String IMAGE_NAME = "vmu.bin";
    private static final long VMU_IMAGE_SIZE = 131072;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final int[] lcdPixels = new int[48 * 32];
    private long lastFrameSeq = -1;
    private boolean haveFrame = false;
    private int buttonMask = 0;
    private int seenFxGeneration = -1;

    private GLSurfaceView glView;
    private VmuGlRenderer glRenderer;
    private final FxPipeline fxPipeline = new FxPipeline();
    private TextView statusLabel;
    private TextView gameLabel;

    private String imagePath;

    private final Runnable lcdLoop = new Runnable() {
        @Override
        public void run() {
            pumpFrame();
            ui.postDelayed(this, 33);
        }
    };

    private static final int REQ_IMPORT = 1001;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FxSettings.load(this);
        buildUi();
        enterImmersive();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        imagePath = prefs.getString(KEY_IMAGE_PATH, null);
        if (imagePath != null && new File(imagePath).exists()) {
            startSession();
        } else {
            statusLabel.setText("No VMU loaded — tap Load VMU and pick your VMU image file.");
        }
        ui.post(lcdLoop);
        UpdateChecker.checkForUpdate(this);
    }

    /** v3: true full screen — hide the status/notification bar
     * and the bottom navigation bar so the screen is just the
     * VMU. Standard immersive behavior: an edge swipe brings the
     * bars back temporarily. */
    private void enterImmersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                c.hide(WindowInsets.Type.systemBars());
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus)
            enterImmersive();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (glView != null)
            glView.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (glView != null)
            glView.onPause();
        if (NativeVmu.isActive())
            NativeVmu.saveNow();
    }

    @Override
    protected void onDestroy() {
        NativeVmu.stop();
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // UI construction (programmatic — no layouts, like Xue's other apps)
    // ------------------------------------------------------------------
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

    /** A top-group button: same slate as v1, sized to share a
     * four-across row. */
    private Button makeTopButton(String text) {
        Button b = makeButton(text);
        b.setTextSize(13);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setSingleLine(true);
        b.setPadding(dp(4), 0, dp(4), 0);
        return b;
    }

    /** v3: ONE size spec for all four top-row buttons — equal
     * weight width and one fixed height — so Load VMU / Save /
     * VMU Link / VMU Screen all render exactly the same size
     * (in v2 the VMU Screen button came out smaller). The only
     * difference between slots is the gap after the button. */
    private LinearLayout.LayoutParams topButtonLp(boolean last) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, dp(52), 1);
        if (!last)
            lp.rightMargin = dp(6);
        return lp;
    }

    /** The Pause pill keeps its v1 colors (slate, white text) —
     * v2 changed only its shape, to a pill. */
    private Button makePillButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        GradientDrawable d = new GradientDrawable();
        d.setColor(0xFF263238);
        d.setCornerRadius(dp(24));
        b.setBackground(d);
        return b;
    }

    /** v4: one short, light vibration tick per button press, so
     * every button in the app feels the same. Fired on
     * press-down, never on release. */
    private void tick() {
        Vibrator vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vib != null)
            vib.vibrate(VibrationEffect.createOneShot(
                    25, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    /** v4: the top-row buttons are click-driven; this listener
     * only adds the press-down tick and lets the click through. */
    private final View.OnTouchListener tickOnDown = (v, ev) -> {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN)
            tick();
        return false;
    };

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        gameLabel = new TextView(this);
        gameLabel.setTextColor(0xFF9E9E9E);
        gameLabel.setTextSize(13);
        gameLabel.setText("XVMU");
        root.addView(gameLabel);

        // The VMU screen display: XD's GL pipeline in a 4:3 area
        // (wider than the picture's 3:2, so the scale modes have
        // room to differ — Full Width letterboxes, Zoom crops,
        // Pixel Perfect sits at a whole multiple).
        glRenderer = new VmuGlRenderer(this);
        glRenderer.loadPackSources();
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setRenderer(glRenderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        int displayW = getResources().getDisplayMetrics().widthPixels - dp(24);
        LinearLayout.LayoutParams glLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, displayW * 3 / 4);
        glLp.topMargin = dp(8);
        root.addView(glView, glLp);

        // Top group, directly under the screen: Load VMU / Save /
        // VMU Link / VMU Screen in one row…
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(10);
        root.addView(topRow, tLp);

        Button loadButton = makeTopButton("Load VMU");
        loadButton.setOnClickListener(v -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            startActivityForResult(pick, REQ_IMPORT);
        });
        Button saveButton = makeTopButton("Save");
        saveButton.setOnClickListener(v -> {
            if (NativeVmu.saveNow())
                toast("Saved");
            else
                toast("Nothing to save — load a VMU first");
        });
        Button linkButton = makeTopButton("VMU Link");
        linkButton.setOnClickListener(v ->
                startActivity(new Intent(this, LinkActivity.class)));
        Button screenButton = makeTopButton("VMU Screen");
        screenButton.setOnClickListener(v ->
                startActivity(new Intent(this, ScreenSettingsActivity.class)));
        loadButton.setOnTouchListener(tickOnDown);
        saveButton.setOnTouchListener(tickOnDown);
        linkButton.setOnTouchListener(tickOnDown);
        screenButton.setOnTouchListener(tickOnDown);
        topRow.addView(loadButton, topButtonLp(false));
        topRow.addView(saveButton, topButtonLp(false));
        topRow.addView(linkButton, topButtonLp(false));
        topRow.addView(screenButton, topButtonLp(true));

        // …with Pause centered directly underneath, as a pill.
        LinearLayout sleepRow = new LinearLayout(this);
        sleepRow.setOrientation(LinearLayout.HORIZONTAL);
        sleepRow.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(8);
        root.addView(sleepRow, sLp);
        Button btnSleep = makePillButton("Pause");
        bindGameButton(btnSleep, 64);
        sleepRow.addView(btnSleep, new LinearLayout.LayoutParams(dp(150), dp(48)));

        statusLabel = new TextView(this);
        statusLabel.setTextColor(Color.WHITE);
        statusLabel.setTextSize(14);
        // v3: centered — v2's "Playing: ..." text hugged the left.
        statusLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(10);
        root.addView(statusLabel, stLp);

        // Everything below the status is empty space; the controls
        // anchor to the very bottom of the screen.
        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        // Controls at the bottom: D-pad left (white), A/B right
        // (white too, v4). v3: the whole cluster sits a little
        // higher — a small bottom margin nudges it up off the
        // very bottom edge (Xue: up a little bit, not a big move).
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.bottomMargin = dp(20);
        root.addView(controls, cLp);

        GridLayout pad = new GridLayout(this);
        pad.setColumnCount(3);
        pad.setRowCount(3);
        addPadButton(pad, "", 0, 0, 0);
        addPadButton(pad, "▲", 0, 1, 1);   // Up
        addPadButton(pad, "", 0, 2, 0);
        addPadButton(pad, "◀", 1, 0, 4);   // Left
        addPadButton(pad, "", 1, 1, 0);
        addPadButton(pad, "▶", 1, 2, 8);   // Right
        addPadButton(pad, "", 2, 0, 0);
        addPadButton(pad, "▼", 2, 1, 2);   // Down
        addPadButton(pad, "", 2, 2, 0);
        controls.addView(pad, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout ab = new LinearLayout(this);
        ab.setOrientation(LinearLayout.VERTICAL);
        ab.setGravity(Gravity.CENTER_HORIZONTAL);
        Button btnA = makeButton("A");
        btnA.setBackgroundColor(Color.WHITE); // v4: white, matching the D-pad
        btnA.setTextColor(0xFF222222);
        btnA.setTextSize(20);
        bindGameButton(btnA, 16);
        Button btnB = makeButton("B");
        btnB.setBackgroundColor(Color.WHITE); // v4: white too (was blue in v3)
        btnB.setTextColor(0xFF222222);
        btnB.setTextSize(20);
        bindGameButton(btnB, 32);
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(dp(84), dp(64));
        abLp.bottomMargin = dp(8);
        ab.addView(btnA, abLp);
        ab.addView(btnB, new LinearLayout.LayoutParams(dp(84), dp(64)));
        controls.addView(ab, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        setContentView(root);
    }

    private void addPadButton(GridLayout pad, String label, int row, int col, int bit) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(18);
        b.setTextColor(0xFF222222);
        b.setBackgroundColor(Color.WHITE); // D-pad is white in v2
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                GridLayout.spec(row), GridLayout.spec(col));
        lp.width = dp(60);
        lp.height = dp(60);
        lp.setMargins(dp(2), dp(2), dp(2), dp(2));
        if (bit != 0) {
            bindGameButton(b, bit);
        } else {
            b.setVisibility(View.INVISIBLE);
        }
        pad.addView(b, lp);
    }

    /** Touch press/release drives the emulated gamepad mask. */
    private void bindGameButton(final Button b, final int bit) {
        b.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    tick();
                    buttonMask |= bit;
                    NativeVmu.setButtons(buttonMask);
                    v.setPressed(true);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    buttonMask &= ~bit;
                    NativeVmu.setButtons(buttonMask);
                    v.setPressed(false);
                    return true;
                default:
                    return false;
            }
        });
    }

    // ------------------------------------------------------------------
    // Frame pump: raw snapshot -> CPU stages (FxPipeline) -> GL
    // ------------------------------------------------------------------
    private void pumpFrame() {
        if (FxSettings.generation != seenFxGeneration) {
            seenFxGeneration = FxSettings.generation;
            fxPipeline.resetGhost();
        }
        long seq = NativeVmu.frameSeq();
        boolean changed = seq != lastFrameSeq;
        if (changed) {
            lastFrameSeq = seq;
            if (NativeVmu.copyPixels(lcdPixels))
                haveFrame = true;
        }
        if (haveFrame && (changed || fxPipeline.isSettling())) {
            glRenderer.setFx(FxSettings.snapshot());
            glRenderer.setFrame(fxPipeline.process(lcdPixels));
            glView.requestRender();
        }
    }

    // ------------------------------------------------------------------
    // Session + image import (unchanged from v1)
    // ------------------------------------------------------------------
    private void startSession() {
        String err = NativeVmu.start(imagePath);
        if (!err.isEmpty()) {
            statusLabel.setText(err);
            return;
        }
        String game = NativeVmu.gameName();
        gameLabel.setText(game.isEmpty() ? "XVMU" : "XVMU — " + game.trim());
        statusLabel.setText(game.isEmpty()
                ? "VMU running (no game file inside this image)."
                : "Playing: " + game.trim());
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null)
            return;
        Uri uri = data.getData();
        if (uri != null)
            onImagePicked(uri);
    }

    private void onImagePicked(Uri uri) {
        File tmp = new File(getFilesDir(), "import_tmp.bin");
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null)
                throw new IllegalStateException("cannot open");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0)
                out.write(buf, 0, n);
        } catch (Throwable t) {
            toast("Could not read that file");
            return;
        }
        long size = tmp.length();
        if (size != VMU_IMAGE_SIZE) {
            tmp.delete();
            toast("That file is " + size + " bytes — a VMU image is exactly 131,072 bytes");
            return;
        }
        String game = NativeVmu.inspectImage(tmp.getAbsolutePath());
        if (game == null) {
            tmp.delete();
            toast("That file isn't a usable VMU image (unformatted or corrupt)");
            return;
        }
        // The app keeps its own copy under a fixed name; the session
        // autosaves back into it.
        File dest = new File(getFilesDir(), IMAGE_NAME);
        NativeVmu.stop();
        if (dest.exists())
            dest.delete();
        if (!tmp.renameTo(dest)) {
            toast("Could not store the VMU image");
            return;
        }
        imagePath = dest.getAbsolutePath();
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_IMAGE_PATH, imagePath).apply();
        startSession();
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }
}
