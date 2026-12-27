package com.xue.xvmu;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * XVMU — a standalone VMU in an app.
 *
 * vc8 (1.7) — the frozen design build (Xue, 2026-12-27):
 *  - The whole page is true-black OLED; on it sits the VMU body
 *    in the picked colorway (BodyColors — twelve, all recolors
 *    of the clear master, drawn by VmuArt). Translucent shells
 *    show the fake hardware inside; the Retroid D-pad (four
 *    raised arms, X groove, triangle arrows) is solid on every
 *    shell; A/B are round; no screws anywhere.
 *  - A green activity LED at the body's top-center tip flickers
 *    at RANDOM intervals. A battery strip of three pills
 *    (GREEN / YELLOW / RED) rides the right rim beside the
 *    screen; exactly one is lit, steady, from the phone's real
 *    battery level.
 *  - The VMU screen itself is untouched (XD's GL pipeline).
 *  - Screen and Link are SLIDE-OUT menus now, not separate
 *    screens: Screen slides in from the side, Link slides up
 *    from below — both stop under the VMU screen, which is
 *    never covered. Menu rows use the Premium-style design
 *    (dark rounded row cards, circle icon, bold title + plain
 *    description, control as a filled pill on the right) with a
 *    BLACK accent on the all-black OLED theme.
 *  - The same body ships as a home-screen widget
 *    (XvmuWidgetProvider); the color pick applies to both.
 *
 * The VMU itself is libevmu (XD's vendored core); the link is
 * XD's vmu_link transport, so this app and XD speak the same
 * protocol.
 *
 * vc9 (1.8) — fixes from Xue's live test of 1.7:
 *  - Back with a panel open closed the whole app on his
 *    phone: with targetSdk 36, Android 15+ routes Back to
 *    predictive back and never calls onBackPressed. The
 *    manifest now opts out (enableOnBackInvokedCallback=
 *    false) and dispatchKeyEvent closes an open panel first
 *    as a second line of defense.
 *  - The Screen panel filled the whole display on tall
 *    portrait screens; it is now a partial-height sheet
 *    (Link keeps the full layer — its keyboard needs it).
 *  - The D-pad / A/B cluster no longer stretches to the
 *    bottom of a tall screen: it sits grouped under the
 *    info block like the design renders, A/B close together.
 *  - The top LED dot read as tiny and static: the view is
 *    bigger with a larger glowing core, and the flicker
 *    runs in short irregular bursts.
 *  - BodyColors values are sampled from the design renders
 *    (see BodyColors), with a one-time 1.6 color migration.
 *
 * vc11 (1.10) — direction change from Xue's 1.8/1.9 test:
 *  - The body fills the full screen height again (1.7
 *    style): vc10's 9% top-margin drop is removed and the
 *    weighted spacer is back, so the D-pad / A/B cluster
 *    sits low at the bottom — but the cluster keeps vc9's
 *    compact A/B grouping.
 *  - Off-White and White RGB shells are true white now
 *    (they rendered warm cream); see BodyColors.
 *
 * vc12 (1.11) — one layout change from Xue's 1.10 test:
 *  - The A and B buttons sat too far down: the control
 *    row's bottom margin grows by 28dp (10 -> 38), so the
 *    whole row (D-pad + A/B cluster) rises off the bottom
 *    edge together, alignment and cluster geometry
 *    unchanged.
 *
 * vc13 (1.12) — one layout change from Xue's 1.11 test:
 *  - The Screen sheet's top edge landed below the
 *    Load/Save/Link/Screen row, leaving a strip of colored
 *    body visible between the LCD and the black panel.
 *    The sheet now fills the whole panel layer (was 62%):
 *    the layer's top already sits at the bezel's bottom
 *    edge, so the sheet's top edge sits immediately under
 *    the LCD and the button row is fully covered.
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
    private int frameSaveTick = 0;

    private GLSurfaceView glView;
    private VmuGlRenderer glRenderer;
    private LinearLayout bodyRoot;
    private FrameLayout bodyFrame;
    private FrameLayout bezel;
    private final FxPipeline fxPipeline = new FxPipeline();
    private TextView statusLabel;
    private TextView gameLabel;

    private LedView ledView;
    private BatteryStripView batteryStrip;
    private DpadView dpadView;
    private Button[] topButtons;
    private Button pauseButton;
    private Button btnA, btnB;

    // Slide-out panels
    private FrameLayout panelLayer;
    private LinearLayout screenPanel;
    private LinearLayout linkPanel;
    private boolean screenOpen = false;
    private boolean linkOpen = false;

    // Screen panel controls
    private Button scaleButton, patternButton, ccButton, ghostButton, filterButton;
    private SeekBar strengthSeek, ghostSeek;
    private TextView strengthValue, ghostValue, bodyColorValue;
    private View[] swatches;

    // Link panel controls + NSD state (ported from the old
    // LinkActivity; behavior unchanged)
    private static final String NSD_SERVICE_TYPE = "_xdvmulink._tcp";
    private static final String NSD_SERVICE_NAME = "XD VMU Link";
    private static final int LINK_PORT = 52100;
    private TextView linkStatusLabel;
    private LinearLayout hostListBox;
    private EditText ipField;
    private Button hostButton, unplugButton;
    private NsdManager nsd;
    private WifiManager.MulticastLock multicastLock;
    private boolean discovering = false;
    private boolean registered = false;
    private NsdManager.RegistrationListener registrationListener;
    private NsdManager.DiscoveryListener discoveryListener;
    private final Map<String, String> foundHosts = new LinkedHashMap<>();
    private boolean resolving = false;

    private String imagePath;
    private final Random rnd = new Random();

    private final Runnable lcdLoop = new Runnable() {
        @Override
        public void run() {
            pumpFrame();
            ui.postDelayed(this, 33);
        }
    };

    private boolean ledOn = true;

    /** The activity LED flicker: short irregular bursts with
     * the occasional longer dark pause, like a real activity
     * light — never a steady blink. (vc9: the vc8 loop could
     * sit in one state for up to ~2.6 s at a time, which read
     * as a static dot; bursts keep it visibly alive.) */
    private final Runnable ledLoop = new Runnable() {
        @Override
        public void run() {
            if (ledView == null)
                return;
            ledOn = !ledOn;
            ledView.setOn(ledOn);
            int delay;
            if (ledOn) {
                delay = 40 + rnd.nextInt(320);      // brief flash
            } else if (rnd.nextInt(100) < 14) {
                delay = 700 + rnd.nextInt(1400);    // occasional pause
            } else {
                delay = 50 + rnd.nextInt(260);      // short gap
            }
            ui.postDelayed(this, delay);
        }
    };

    private final Runnable batteryLoop = new Runnable() {
        @Override
        public void run() {
            refreshBattery();
            ui.postDelayed(this, 30000);
        }
    };

    private final Runnable linkPoll = new Runnable() {
        @Override
        public void run() {
            if (linkOpen) {
                refreshLinkStatus();
                ui.postDelayed(this, 500);
            }
        }
    };

    private static final int REQ_IMPORT = 1001;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FxSettings.load(this);
        nsd = (NsdManager) getSystemService(Context.NSD_SERVICE);
        buildUi();
        enterImmersive();

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        imagePath = prefs.getString(KEY_IMAGE_PATH, null);
        if (imagePath != null && new File(imagePath).exists()) {
            startSession();
        } else {
            statusLabel.setText("No VMU loaded — tap Load and pick your VMU image file.");
        }
        ui.post(lcdLoop);
        UpdateChecker.checkForUpdate(this);
    }

    /** True full screen — hide the status/notification bar and
     * the bottom navigation bar so the screen is just the VMU. */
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
        applyBodyColor();
        refreshBattery();
        ui.post(ledLoop);
        ui.post(batteryLoop);
        if (glView != null)
            glView.onResume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(ledLoop);
        ui.removeCallbacks(batteryLoop);
        if (linkOpen)
            closeLinkPanel();
        if (glView != null)
            glView.onPause();
        if (NativeVmu.isActive())
            NativeVmu.saveNow();
        saveWidgetFrame(true);
    }

    @Override
    protected void onDestroy() {
        stopDiscoveryQuietly();
        unregisterServiceQuietly();
        releaseMulticastLock();
        NativeVmu.stop();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (screenOpen) {
            closeScreenPanel();
            return;
        }
        if (linkOpen) {
            closeLinkPanel();
            return;
        }
        super.onBackPressed();
    }

    /** Second line of defense for the vc8 back bug: catch the
     * Back key at dispatch time, before any view can swallow
     * it, and close an open panel instead of finishing. (The
     * root fix is in the manifest: opting out of predictive
     * back so onBackPressed is called at all on Android 15+.) */
    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (event.getKeyCode() == android.view.KeyEvent.KEYCODE_BACK
                && event.getAction() == android.view.KeyEvent.ACTION_DOWN
                && event.getRepeatCount() == 0) {
            if (screenOpen) {
                closeScreenPanel();
                return true;
            }
            if (linkOpen) {
                closeLinkPanel();
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    // ------------------------------------------------------------------
    // UI construction (programmatic — no layouts, like Xue's other apps)
    // ------------------------------------------------------------------
    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable shell(int light, int dark, int edge, int radius) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{light, dark});
        g.setCornerRadius(dp(radius));
        g.setStroke(dp(1), edge);
        return g;
    }

    private int darken(int color) {
        float f = 0.72f;
        return Color.rgb((int) (Color.red(color) * f),
                (int) (Color.green(color) * f), (int) (Color.blue(color) * f))
                | (color & 0xff000000);
    }

    /** One short, light vibration tick per button press. */
    private void tick() {
        Vibrator vib = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        if (vib != null)
            vib.vibrate(VibrationEffect.createOneShot(
                    25, VibrationEffect.DEFAULT_AMPLITUDE));
    }

    private final View.OnTouchListener tickOnDown = (v, ev) -> {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN)
            tick();
        return false;
    };

    private void buildUi() {
        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Color.BLACK);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.BLACK);
        scroll.setFillViewport(true);
        page.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        bodyFrame = new FrameLayout(this);
        scroll.addView(bodyFrame, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        bodyRoot = root;
        int w = Math.min(dp(430), getResources().getDisplayMetrics().widthPixels - dp(16));
        int h = getResources().getDisplayMetrics().heightPixels - dp(16);
        int padSize = Math.max(dp(34), Math.min(dp(56), (w - dp(110)) / 4));
        root.setPadding(dp(12), dp(6), dp(12), dp(12));
        FrameLayout.LayoutParams bodyLp = new FrameLayout.LayoutParams(
                w, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL);
        // vc11: the body fills the full screen height again,
        // like 1.7. The page ScrollView has fillViewport on,
        // so bodyFrame is stretched to the viewport height
        // and this MATCH_PARENT root fills it; the weighted
        // spacer below the info block then pushes the
        // control cluster down to the bottom. (vc10's 9%
        // top-margin drop is gone — the owner changed
        // direction after testing 1.8/1.9: full screen,
        // buttons low.) The minimum height is a backstop
        // so the shell still fills the screen even if the
        // frame measures short.
        root.setMinimumHeight(h);
        bodyFrame.addView(root, bodyLp);

        // Activity LED at the very top-center tip of the body.
        // (vc9: a bigger stage — in vc8 the view was 30x16dp
        // with a ~2.4dp core, which read as a tiny static dot.)
        ledView = new LedView(this);
        LinearLayout.LayoutParams ledLp = new LinearLayout.LayoutParams(dp(52), dp(30));
        ledLp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(ledView, ledLp);

        // The VMU screen display: XD's GL pipeline in a 4:3 area.
        // The screen itself is untouched by the restyle.
        glRenderer = new VmuGlRenderer(this);
        glRenderer.loadPackSources();
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setRenderer(glRenderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        int displayW = Math.min(w - dp(48), Math.max(dp(152), (h - dp(282) - 3 * padSize) * 4 / 3));
        LinearLayout.LayoutParams glLp = new LinearLayout.LayoutParams(
                displayW + dp(24), displayW * 3 / 4 + dp(24));
        glLp.topMargin = dp(2);
        glLp.gravity = Gravity.CENTER_HORIZONTAL;
        bezel = new FrameLayout(this);
        bezel.setBackground(shell(0xff253447, 0xff526071, 0xff16202c, 16));
        bezel.setPadding(dp(12), dp(12), dp(12), dp(12));
        bezel.addView(glView);
        root.addView(bezel, glLp);

        // Battery strip: overlaid on the body's right rim,
        // beside the screen (positioned after layout).
        batteryStrip = new BatteryStripView(this);
        bodyFrame.addView(batteryStrip, new FrameLayout.LayoutParams(dp(17), dp(52)));

        // Top group, directly under the screen: Load / Save /
        // Link / Screen in one row.
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.topMargin = dp(10);
        root.addView(topRow, tLp);

        topButtons = new Button[4];
        Button loadButton = makeTopButton("Load");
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
        Button linkButton = makeTopButton("Link");
        linkButton.setOnClickListener(v -> {
            if (linkOpen)
                closeLinkPanel();
            else
                openLinkPanel();
        });
        Button screenButton = makeTopButton("Screen");
        screenButton.setOnClickListener(v -> {
            if (screenOpen)
                closeScreenPanel();
            else
                openScreenPanel();
        });
        topButtons[0] = loadButton;
        topButtons[1] = saveButton;
        topButtons[2] = linkButton;
        topButtons[3] = screenButton;
        for (int i = 0; i < 4; i++) {
            topButtons[i].setOnTouchListener(tickOnDown);
            topRow.addView(topButtons[i], topButtonLp(i == 3));
        }

        // Pause pill centered underneath.
        LinearLayout sleepRow = new LinearLayout(this);
        sleepRow.setOrientation(LinearLayout.HORIZONTAL);
        sleepRow.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(8);
        root.addView(sleepRow, sLp);
        pauseButton = new Button(this);
        pauseButton.setText("Pause");
        pauseButton.setTextSize(15);
        bindGameButton(pauseButton, 64);
        sleepRow.addView(pauseButton, new LinearLayout.LayoutParams(dp(150), dp(48)));

        // Black info block: line 1 "XVMU — <game>", line 2 the
        // status line. Always near-black, whatever body color.
        gameLabel = new TextView(this);
        gameLabel.setTextColor(0xffffffff);
        gameLabel.setGravity(Gravity.CENTER);
        gameLabel.setLetterSpacing(.12f);
        gameLabel.setSingleLine(true);
        gameLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        gameLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        gameLabel.setTextSize(15);
        gameLabel.setText("XVMU");
        statusLabel = new TextView(this);
        statusLabel.setTextColor(0xff7fb2e5);
        statusLabel.setTextSize(14);
        statusLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        statusLabel.setSingleLine(true);
        statusLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);

        LinearLayout infoBlock = new LinearLayout(this);
        infoBlock.setOrientation(LinearLayout.VERTICAL);
        infoBlock.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable infoBg = new GradientDrawable();
        infoBg.setColor(0xff0a0c0e);
        infoBg.setCornerRadius(dp(14));
        infoBlock.setBackground(infoBg);
        infoBlock.setPadding(dp(12), dp(12), dp(12), dp(12));
        infoBlock.addView(gameLabel, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(3);
        infoBlock.addView(statusLabel, stLp);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        infoLp.topMargin = dp(10);
        root.addView(infoBlock, infoLp);

        // Fixed breathing room directly under the info
        // block (kept from vc9).
        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(14)));

        // vc11: the flexible spacer is BACK (vc9 removed it;
        // vc8 had it). It absorbs whatever screen height the
        // fixed content doesn't use, so with the full-height
        // body the D-pad / A/B cluster sits LOW, down at the
        // bottom like 1.7 — while the cluster itself keeps
        // vc9's compact grouping: A and B close together on
        // their diagonal, NOT stretched to opposite corners.
        View flexSpacer = new View(this);
        root.addView(flexSpacer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        // vc15: another 28dp of bottom spacing on top of
        // vc14's 66 (10 -> 38 -> 66 -> 94) — Xue found
        // the buttons still too low in 1.13; the whole
        // control row rises further off the bottom edge.
        cLp.bottomMargin = dp(94);
        root.addView(controls, cLp);

        // The Retroid D-pad (custom view; VmuArt draws it).
        dpadView = new DpadView(this);
        dpadView.setListener(new DpadView.Listener() {
            @Override
            public void onPadMask(int mask) {
                buttonMask = (buttonMask & ~15) | mask;
                NativeVmu.setButtons(buttonMask);
            }

            @Override
            public void onPadTick() {
                tick();
            }
        });
        int dpadPx = Math.min(dp(168), (w - dp(24)) * 42 / 100);
        controls.addView(dpadView, new LinearLayout.LayoutParams(dpadPx, dpadPx));

        // A/B: B upper-right, A lower-left — the real VMU
        // diagonal, as in the approved mockups.
        FrameLayout abCluster = new FrameLayout(this);
        int abBtn = Math.min(dp(74), (w - dp(24)) * 19 / 100);
        btnB = makeRoundButton("B");
        bindGameButton(btnB, 32);
        FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(abBtn, abBtn);
        bLp.gravity = Gravity.TOP | Gravity.RIGHT;
        abCluster.addView(btnB, bLp);
        btnA = makeRoundButton("A");
        bindGameButton(btnA, 16);
        FrameLayout.LayoutParams aLp = new FrameLayout.LayoutParams(abBtn, abBtn);
        aLp.gravity = Gravity.BOTTOM | Gravity.LEFT;
        abCluster.addView(btnA, aLp);
        // vc9: a flexible gap pushes the A/B pair to the right
        // side (as in the renders) without stretching the pair
        // itself. In vc8 the cluster took all the remaining
        // row width, which pulled A and B to opposite edges of
        // the screen. The cluster is now a fixed compact size,
        // so A and B stay close together on the VMU diagonal.
        View midGap = new View(this);
        controls.addView(midGap, new LinearLayout.LayoutParams(0, 1, 1));
        LinearLayout.LayoutParams abWrap = new LinearLayout.LayoutParams(
                (int) (abBtn * 1.85f), (int) (abBtn * 1.78f));
        // vc16 (1.15): the owner asked for A/B further
        // left. A 16dp right margin on the cluster pulls
        // the whole pair 16dp left (the weighted midGap
        // absorbs it); A and B keep their close grouping
        // and the row's height is unchanged.
        abWrap.rightMargin = dp(16);
        controls.addView(abCluster, abWrap);

        // Slide-out panels live in a layer that starts exactly
        // under the VMU screen (positioned after layout).
        panelLayer = new FrameLayout(this);
        panelLayer.setVisibility(View.INVISIBLE);
        page.addView(panelLayer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        buildScreenPanel();
        buildLinkPanel();

        applyBodyColor();
        setContentView(page);

        page.getViewTreeObserver().addOnGlobalLayoutListener(
                new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override
                    public void onGlobalLayout() {
                        positionOverlays(page);
                    }
                });
    }

    /** Places the battery strip on the body's right rim beside
     * the screen, and the panel layer's top exactly at the
     * screen's bottom edge, so a panel can never cover it. */
    private void positionOverlays(FrameLayout page) {
        if (bezel == null || bodyFrame == null)
            return;
        Rect r = new Rect();
        bodyFrame.offsetDescendantRectToMyCoords(bezel, r);
        // Strip: straddling the body's right edge, upper screen area.
        FrameLayout.LayoutParams slp = (FrameLayout.LayoutParams) batteryStrip.getLayoutParams();
        int stripX = bodyRoot.getLeft() + bodyRoot.getWidth() - slp.width / 2 - dp(1);
        int stripY = r.top + dp(16);
        if (slp.leftMargin != stripX || slp.topMargin != stripY) {
            slp.leftMargin = stripX;
            slp.topMargin = stripY;
            batteryStrip.setLayoutParams(slp);
        }
        // Panel layer: from the bezel's bottom edge to the
        // bottom of the page.
        Rect pr = new Rect();
        page.offsetDescendantRectToMyCoords(bezel, pr);
        FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) panelLayer.getLayoutParams();
        int top = pr.bottom + dp(4);
        if (plp.topMargin != top) {
            plp.topMargin = top;
            panelLayer.setLayoutParams(plp);
        }
        // vc9: the Screen panel was a partial-height sheet
        // anchored to the bottom of the layer, so the body's
        // top rows stayed visible above it. (In vc8 it filled
        // the whole layer and buried the body on tall
        // portrait screens.)
        // vc13: Xue's 1.11 test — the 62% sheet's top edge
        // landed below the Load/Save/Link/Screen row, leaving
        // a strip of colored body visible between the LCD and
        // the black sheet. The sheet now takes the FULL layer
        // height: the layer's top already sits at the bezel's
        // bottom edge (+4dp), so a full-height, bottom-
        // anchored sheet puts its top edge immediately under
        // the LCD and covers the button row completely. The
        // Link panel keeps the full layer too: its keyboard
        // needs the room.
        if (screenPanel != null && page.getHeight() > top) {
            FrameLayout.LayoutParams shLp =
                    (FrameLayout.LayoutParams) screenPanel.getLayoutParams();
            int sheetH = Math.max(dp(260), page.getHeight() - top);
            if (shLp.height != sheetH || shLp.gravity != Gravity.BOTTOM) {
                shLp.height = sheetH;
                shLp.gravity = Gravity.BOTTOM;
                screenPanel.setLayoutParams(shLp);
            }
        }
    }

    private Button makeTopButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setSingleLine(true);
        b.setPadding(dp(4), 0, dp(4), 0);
        b.setAllCaps(false);
        return b;
    }

    private LinearLayout.LayoutParams topButtonLp(boolean last) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1);
        if (!last)
            lp.rightMargin = dp(6);
        return lp;
    }

    private Button makeRoundButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(22);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setPadding(0, 0, 0, 0);
        b.setAllCaps(false);
        return b;
    }

    /** Paints body + controls in the picked colorway. Called at
     * build time and on resume, so a color picked in the Screen
     * panel is live the moment the panel closes. */
    private void applyBodyColor() {
        if (bodyRoot == null)
            return;
        int i = BodyColors.load(this);
        bodyRoot.setBackground(new VmuArt.ShellDrawable(i, dp(34)));
        for (int s = 0; s < 4; s++) {
            android.graphics.drawable.StateListDrawable states =
                    new android.graphics.drawable.StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed},
                    shell(darken(BodyColors.topLight(i, s)), darken(BodyColors.topDark(i, s)),
                            BodyColors.EDGE[i], 14));
            states.addState(new int[0],
                    shell(BodyColors.topLight(i, s), BodyColors.topDark(i, s),
                            BodyColors.EDGE[i], 14));
            topButtons[s].setBackground(states);
            topButtons[s].setTextColor(BodyColors.BTN_TEXT[i]);
        }
        GradientDrawable pauseBg = new GradientDrawable();
        pauseBg.setColor(BodyColors.PAUSE_BG[i]);
        pauseBg.setCornerRadius(dp(24));
        pauseButton.setBackground(pauseBg);
        pauseButton.setTextColor(BodyColors.PAUSE_TEXT[i]);
        btnA.setBackground(roundStates(
                BodyColors.A_LIGHT[i], BodyColors.A_DARK[i]));
        btnA.setTextColor(BodyColors.AB_TEXT[i]);
        btnB.setBackground(roundStates(
                BodyColors.B_LIGHT[i], BodyColors.B_DARK[i]));
        btnB.setTextColor(BodyColors.AB_TEXT[i]);
        if (dpadView != null)
            dpadView.setColorway(i);
    }

    private android.graphics.drawable.StateListDrawable roundStates(int light, int dark) {
        android.graphics.drawable.StateListDrawable states =
                new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},
                roundGradient(darken(light), darken(dark)));
        states.addState(new int[0], roundGradient(light, dark));
        return states;
    }

    private GradientDrawable roundGradient(int light, int dark) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        g.setGradientRadius(0.85f);
        g.setGradientCenter(0.35f, 0.30f);
        g.setColors(new int[]{light, dark});
        g.setStroke(dp(1), 0x55000000);
        return g;
    }

    private void refreshBattery() {
        if (batteryStrip != null)
            batteryStrip.setBand(VmuArt.batteryBand(
                    XvmuWidgetProvider.batteryPct(this)));
    }

    /** Touch press/release drives the emulated gamepad mask. */
    private void bindGameButton(final Button b, final int bit) {
        b.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    tick();
                    v.getParent().requestDisallowInterceptTouchEvent(true);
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
    // Slide-out panels (Premium-style rows, black accent)
    // ------------------------------------------------------------------
    /** A menu row card: small circle icon on the left, bold
     * title + plain description in the middle, control pill on
     * the right. Dark rounded card on the pure-black panel. */
    private LinearLayout menuRow(String glyph, int glyphColor, String title,
                                 String desc, View control) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable card = new GradientDrawable();
        card.setColor(0xff0b0b0d);
        card.setCornerRadius(dp(16));
        card.setStroke(dp(1), 0xff1e1e24);
        row.setBackground(card);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(8);
        row.setLayoutParams(rlp);

        TextView icon = new TextView(this);
        icon.setText(glyph);
        icon.setTextColor(Color.WHITE);
        icon.setTextSize(15);
        icon.setGravity(Gravity.CENTER);
        icon.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(glyphColor);
        icon.setBackground(circle);
        row.addView(icon, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        tlp.leftMargin = dp(12);
        tlp.rightMargin = dp(10);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        texts.addView(t);
        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextColor(0xff9a9aa2);
        d.setTextSize(12);
        texts.addView(d);
        row.addView(texts, tlp);

        if (control != null)
            row.addView(control);
        return row;
    }

    /** A filled black pill control with a light glow outline. */
    private Button pillButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xff000000);
        g.setCornerRadius(dp(20));
        g.setStroke(dp(1), 0xff3a3a44);
        b.setBackground(g);
        b.setOnTouchListener(tickOnDown);
        return b;
    }

    private SeekBar menuSeek() {
        SeekBar s = new SeekBar(this);
        s.setProgressTintList(ColorStateList.valueOf(0xffffffff));
        s.setThumbTintList(ColorStateList.valueOf(0xffffffff));
        return s;
    }

    private TextView seekValue() {
        TextView t = new TextView(this);
        t.setTextColor(Color.WHITE);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(46));
        return t;
    }

    private LinearLayout panelShell() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(Color.BLACK);
        panel.setPadding(dp(10), dp(4), dp(10), dp(12));
        panel.setVisibility(View.INVISIBLE);
        panelLayer.addView(panel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        return panel;
    }

    private ScrollView panelScroll(LinearLayout panel) {
        ScrollView sc = new ScrollView(this);
        sc.setBackgroundColor(Color.BLACK);
        panel.addView(sc, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        sc.addView(inner, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT));
        returnScTarget = inner;
        return sc;
    }

    private LinearLayout returnScTarget;

    // ---------------- Screen panel ----------------
    private void buildScreenPanel() {
        screenPanel = panelShell();
        panelScroll(screenPanel);
        LinearLayout inner = returnScTarget;

        scaleButton = pillButton("");
        scaleButton.setOnClickListener(v -> {
            FxSettings.scaleMode = (FxSettings.scaleMode + 1) % FxSettings.SCALE_LABELS.length;
            screenChanged();
        });
        inner.addView(menuRow("⤢", 0xff2b4f9e, "Scale",
                "How the VMU picture fits the screen", scaleButton));

        patternButton = pillButton("");
        patternButton.setOnClickListener(v -> {
            FxSettings.pattern = (FxSettings.pattern + 1) % FxSettings.SHADER_LABELS.length;
            screenChanged();
        });
        inner.addView(menuRow("▦", 0xff5e35a8, "Pattern",
                "LCD shader pattern laid over the picture", patternButton));

        strengthSeek = menuSeek();
        strengthSeek.setMax(20);
        strengthSeek.setProgress(FxSettings.strength / 5);
        strengthSeek.setOnSeekBarChangeListener(seekListener(() -> {
            FxSettings.strength = strengthSeek.getProgress() * 5;
            screenChanged();
        }));
        strengthValue = seekValue();
        LinearLayout strengthCtl = seekControl(strengthSeek, strengthValue);
        inner.addView(menuRow("◐", 0xff2e7d46, "Pattern strength",
                "How strong the pattern shows", strengthCtl));

        ccButton = pillButton("");
        ccButton.setOnClickListener(v -> {
            FxSettings.colorCorrection = !FxSettings.colorCorrection;
            screenChanged();
        });
        inner.addView(menuRow("◑", 0xffb8860b, "Colors",
                "Color correction for the LCD palette", ccButton));

        ghostButton = pillButton("");
        ghostButton.setOnClickListener(v -> {
            FxSettings.ghosting = FxSettings.ghosting == FxSettings.GH_OFF
                    ? FxSettings.GH_LIGHT : FxSettings.GH_OFF;
            screenChanged();
        });
        inner.addView(menuRow("☰", 0xff3a6ab5, "Ghosting",
                "LCD motion trail, like the real panel", ghostButton));

        ghostSeek = menuSeek();
        ghostSeek.setMax(19);
        ghostSeek.setProgress(FxSettings.ghostStrength / 5);
        ghostSeek.setOnSeekBarChangeListener(seekListener(() -> {
            FxSettings.ghostStrength = ghostSeek.getProgress() * 5;
            screenChanged();
        }));
        ghostValue = seekValue();
        inner.addView(menuRow("≋", 0xff3a6ab5, "Ghost strength",
                "How long the trail lingers", seekControl(ghostSeek, ghostValue)));

        filterButton = pillButton("");
        filterButton.setOnClickListener(v -> {
            FxSettings.filter = (FxSettings.filter + 1) % FxSettings.FILTER_LABELS.length;
            screenChanged();
        });
        inner.addView(menuRow("✦", 0xff7c1d22, "Scaling filter",
                "Upscaling filter for the picture", filterButton));

        bodyColorValue = seekValue();
        bodyColorValue.setGravity(Gravity.CENTER_VERTICAL);
        inner.addView(menuRow("●", 0xff36455c, "Body color",
                "Applies to the app and the widget", bodyColorValue));

        GridLayout swatchGrid = new GridLayout(this);
        swatchGrid.setColumnCount(6);
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        gridLp.topMargin = dp(8);
        swatchGrid.setLayoutParams(gridLp);
        swatches = new View[BodyColors.NAMES.length];
        for (int i = 0; i < swatches.length; i++) {
            swatches[i] = makeSwatch(i);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(
                    GridLayout.spec(i / 6), GridLayout.spec(i % 6));
            lp.width = 0;
            lp.height = dp(44);
            lp.columnSpec = GridLayout.spec(i % 6, 1f);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            swatchGrid.addView(swatches[i], lp);
        }
        inner.addView(swatchGrid);
        refreshScreenLabels();
    }

    private SeekBar.OnSeekBarChangeListener seekListener(final Runnable onChange) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser)
                    onChange.run();
            }

            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        };
    }

    private LinearLayout seekControl(SeekBar seek, TextView value) {
        LinearLayout ctl = new LinearLayout(this);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        ctl.setGravity(Gravity.CENTER_VERTICAL);
        ctl.addView(seek, new LinearLayout.LayoutParams(
                dp(110), LinearLayout.LayoutParams.WRAP_CONTENT));
        ctl.addView(value);
        return ctl;
    }

    private View makeSwatch(final int idx) {
        View v = new View(this);
        v.setContentDescription(BodyColors.NAMES[idx]);
        v.setOnClickListener(x -> {
            BodyColors.save(this, idx);
            tick();
            applyBodyColor();
            refreshSwatches();
            XvmuWidgetProvider.requestUpdate(this);
        });
        return v;
    }

    private void styleSwatch(View v, int idx, boolean selected) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{BodyColors.LIGHT[idx], BodyColors.DARK[idx]});
        g.setCornerRadius(dp(10));
        g.setStroke(dp(selected ? 3 : 1),
                selected ? Color.WHITE : BodyColors.EDGE[idx]);
        v.setBackground(g);
    }

    private void refreshSwatches() {
        if (swatches == null)
            return;
        int cur = BodyColors.load(this);
        bodyColorValue.setText(BodyColors.NAMES[cur]);
        for (int i = 0; i < swatches.length; i++)
            styleSwatch(swatches[i], i, i == cur);
    }

    private void screenChanged() {
        FxSettings.save(this);
        refreshScreenLabels();
    }

    private void refreshScreenLabels() {
        scaleButton.setText(FxSettings.SCALE_LABELS[FxSettings.scaleMode]);
        patternButton.setText(FxSettings.SHADER_LABELS[FxSettings.pattern]);
        strengthValue.setText(FxSettings.strength + "%");
        if (strengthSeek.getProgress() != FxSettings.strength / 5)
            strengthSeek.setProgress(FxSettings.strength / 5);
        ccButton.setText(FxSettings.colorCorrection ? "On" : "Off");
        ghostButton.setText(FxSettings.ghosting != FxSettings.GH_OFF ? "On" : "Off");
        ghostValue.setText(FxSettings.ghostStrength + "%");
        if (ghostSeek.getProgress() != FxSettings.ghostStrength / 5)
            ghostSeek.setProgress(FxSettings.ghostStrength / 5);
        ghostSeek.setEnabled(FxSettings.ghosting != FxSettings.GH_OFF);
        filterButton.setText(FxSettings.FILTER_LABELS[FxSettings.filter]);
        refreshSwatches();
    }

    private void openScreenPanel() {
        if (linkOpen)
            closeLinkPanel();
        refreshScreenLabels();
        panelLayer.setVisibility(View.VISIBLE);
        screenPanel.setVisibility(View.VISIBLE);
        screenPanel.post(() -> {
            screenPanel.setTranslationX(screenPanel.getWidth());
            screenPanel.animate().translationX(0)
                    .setDuration(240)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        });
        screenOpen = true;
    }

    private void closeScreenPanel() {
        screenOpen = false;
        screenPanel.animate().translationX(screenPanel.getWidth())
                .setDuration(200)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    screenPanel.setVisibility(View.INVISIBLE);
                    if (!linkOpen)
                        panelLayer.setVisibility(View.INVISIBLE);
                })
                .start();
    }

    // ---------------- Link panel ----------------
    private void buildLinkPanel() {
        linkPanel = panelShell();
        panelScroll(linkPanel);
        LinearLayout inner = returnScTarget;

        linkStatusLabel = new TextView(this);
        linkStatusLabel.setTextColor(Color.WHITE);
        linkStatusLabel.setTextSize(14);
        inner.addView(menuRow("⇄", 0xff2e7d46, "VMU Link",
                "Link with XD on the Thor, like two VMUs plugged together",
                linkStatusLabel));

        hostButton = pillButton("Host");
        hostButton.setOnClickListener(v -> hostLink());
        inner.addView(menuRow("⌂", 0xff2b4f9e, "Host a link",
                "This phone hosts; the other VMU joins it", hostButton));

        // Join by IP sits high in the panel, so it stays visible
        // above the on-screen keyboard.
        LinearLayout ipCtl = new LinearLayout(this);
        ipCtl.setOrientation(LinearLayout.HORIZONTAL);
        ipCtl.setGravity(Gravity.CENTER_VERTICAL);
        ipField = new EditText(this);
        ipField.setHint("192.168.1.20");
        ipField.setTextColor(Color.WHITE);
        ipField.setHintTextColor(0xff757575);
        ipField.setTextSize(14);
        ipField.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        ipField.setRawInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        ipField.setSingleLine(true);
        GradientDrawable ipBg = new GradientDrawable();
        ipBg.setColor(0xff000000);
        ipBg.setCornerRadius(dp(12));
        ipBg.setStroke(dp(1), 0xff3a3a44);
        ipField.setBackground(ipBg);
        ipField.setPadding(dp(10), dp(6), dp(10), dp(6));
        ipCtl.addView(ipField, new LinearLayout.LayoutParams(
                dp(132), LinearLayout.LayoutParams.WRAP_CONTENT));
        Button joinButton = pillButton("Join");
        joinButton.setOnClickListener(v -> {
            String ip = ipField.getText().toString().trim();
            if (ip.isEmpty()) {
                toast("Type the host's IP first");
                return;
            }
            joinLink(ip);
        });
        LinearLayout.LayoutParams jLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        jLp.leftMargin = dp(8);
        ipCtl.addView(joinButton, jLp);
        inner.addView(menuRow("➜", 0xff5e35a8, "Join by IP",
                "Type the host's address and join it", ipCtl));

        TextView foundLabel = new TextView(this);
        foundLabel.setText("Hosts on your Wi-Fi:");
        foundLabel.setTextColor(0xff9a9aa2);
        foundLabel.setTextSize(13);
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.topMargin = dp(12);
        fLp.leftMargin = dp(4);
        inner.addView(foundLabel, fLp);
        hostListBox = new LinearLayout(this);
        hostListBox.setOrientation(LinearLayout.VERTICAL);
        inner.addView(hostListBox);

        unplugButton = pillButton("Unplug");
        unplugButton.setOnClickListener(v -> unplugLink());
        inner.addView(menuRow("✕", 0xff7c1d22, "Unplug",
                "End the link session", unplugButton));

        Button resetButton = pillButton("Reset");
        resetButton.setOnClickListener(v -> {
            NativeVmu.linkReset();
            toast("VMU reset");
        });
        inner.addView(menuRow("↺", 0xffb8860b, "Reset VMU",
                "Reset the emulated VMU", resetButton));

        TextView hint = new TextView(this);
        hint.setText("The link stays up while you play. Back closes this menu.");
        hint.setTextColor(0xff9a9aa2);
        hint.setTextSize(12);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.topMargin = dp(12);
        hLp.leftMargin = dp(4);
        inner.addView(hint, hLp);
    }

    private void openLinkPanel() {
        if (screenOpen)
            closeScreenPanel();
        panelLayer.setVisibility(View.VISIBLE);
        linkPanel.setVisibility(View.VISIBLE);
        linkPanel.post(() -> {
            linkPanel.setTranslationY(linkPanel.getHeight());
            linkPanel.animate().translationY(0)
                    .setDuration(240)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        });
        linkOpen = true;
        acquireMulticastLock();
        if (NativeVmu.linkState() == NativeVmu.LINK_IDLE)
            startDiscovery();
        refreshLinkStatus();
        ui.post(linkPoll);
    }

    private void closeLinkPanel() {
        linkOpen = false;
        ui.removeCallbacks(linkPoll);
        stopDiscoveryQuietly();
        releaseMulticastLock();
        linkPanel.animate().translationY(linkPanel.getHeight())
                .setDuration(200)
                .setInterpolator(new DecelerateInterpolator())
                .withEndAction(() -> {
                    linkPanel.setVisibility(View.INVISIBLE);
                    if (!screenOpen)
                        panelLayer.setVisibility(View.INVISIBLE);
                })
                .start();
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
    // Same service type and name XD uses. (Ported from the old
    // LinkActivity unchanged.)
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
        if (hostListBox == null)
            return;
        hostListBox.removeAllViews();
        for (final Map.Entry<String, String> e : foundHosts.entrySet()) {
            Button row = pillButton(e.getKey() + " — " + e.getValue());
            row.setOnClickListener(v -> joinLink(e.getValue()));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(6);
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

    // ------------------------------------------------------------------
    // Frame pump: raw snapshot -> CPU stages (FxPipeline) -> GL.
    // Also saves the widget's frame a few times a minute.
    // ------------------------------------------------------------------
    private int[] lastProcessedFrame;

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
            int[] processed = fxPipeline.process(lcdPixels);
            lastProcessedFrame = processed;
            glRenderer.setFrame(processed);
            glView.requestRender();
            if (changed && ++frameSaveTick % 150 == 0)
                saveWidgetFrame(false);
        }
    }

    /** Saves the current LCD frame (the FX pipeline's output)
     * as the widget's screen picture. */
    private void saveWidgetFrame(boolean force) {
        if (lastProcessedFrame == null)
            return;
        try {
            Bitmap small = Bitmap.createBitmap(lastProcessedFrame, 48, 32,
                    Bitmap.Config.ARGB_8888);
            Bitmap big = Bitmap.createScaledBitmap(small, 192, 128, false);
            File f = new File(getFilesDir(), VmuArt.FRAME_FILE);
            try (OutputStream out = new FileOutputStream(f)) {
                big.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            XvmuWidgetProvider.requestUpdate(this);
        } catch (Throwable ignored) {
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
        // The widget's info block shows the same game name.
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(VmuArt.PREF_GAME, game.trim()).apply();
        XvmuWidgetProvider.requestUpdate(this);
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
