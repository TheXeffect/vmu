package com.xue.xvmu;

import android.app.Activity;
import android.graphics.Color;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * XVMU v2: the VMU Screen settings as their OWN dedicated menu —
 * a full screen that fits the phone, not a panel pulled up from
 * the bottom (Xue: bottom pull-ups get cut off on the phone).
 *
 * The option set is XD's VMU Screen panel, ported whole (see
 * FxSettings): scale modes, shader patterns, pattern strength,
 * color correction, LCD ghosting (+ its strength), scaling
 * filters. The preview at the top is the live VMU through the
 * same GL pipeline the main screen uses, so every change shows
 * itself as it is made; settings save the moment they change and
 * the main screen picks them up from FxSettings. The Android
 * Back key returns to the VMU (no in-screen Back button — Xue's
 * rule).
 */
public class ScreenSettingsActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final int[] lcdPixels = new int[48 * 32];
    private long lastFrameSeq = -1;
    private boolean haveFrame = false;
    private int seenGeneration = -1;

    private GLSurfaceView glView;
    private VmuGlRenderer glRenderer;
    private final FxPipeline fxPipeline = new FxPipeline();

    private Button scaleButton;
    private Button patternButton;
    private TextView strengthValue;
    private SeekBar strengthSeek;
    private Button ccButton;
    private Button ghostButton;
    private TextView ghostValue;
    private SeekBar ghostSeek;
    private Button filterButton;

    private final Runnable previewLoop = new Runnable() {
        @Override
        public void run() {
            pumpFrame();
            ui.postDelayed(this, 33);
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
        FxSettings.load(this);
        buildUi();
        refreshLabels();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (glView != null)
            glView.onResume();
        ui.post(previewLoop);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(previewLoop);
        if (glView != null)
            glView.onPause();
        super.onPause();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(12), dp(12), dp(12), dp(12));

        TextView title = new TextView(this);
        title.setText("VMU Screen");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("The preview is live and settings save as you change them. Back returns to the VMU.");
        hint.setTextColor(0xFF9E9E9E);
        hint.setTextSize(13);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(4);
        root.addView(hint, hintLp);

        // Live preview: the VMU through the same GL pipeline.
        glRenderer = new VmuGlRenderer(this);
        glRenderer.loadPackSources();
        glView = new GLSurfaceView(this);
        glView.setEGLContextClientVersion(2);
        glView.setRenderer(glRenderer);
        glView.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        int previewW = getResources().getDisplayMetrics().widthPixels - dp(24);
        LinearLayout.LayoutParams glLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, previewW / 2);
        glLp.topMargin = dp(10);
        root.addView(glView, glLp);

        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rowsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rowsLp.topMargin = dp(8);
        rows.setLayoutParams(rowsLp);

        // Scale (GBA DS's scale modes): tap cycles Pixel Perfect /
        // Full Width / Zoom / Stretch / Edge Stretch.
        scaleButton = makeButton("");
        scaleButton.setOnClickListener(v -> {
            FxSettings.scaleMode = (FxSettings.scaleMode + 1) % FxSettings.SCALE_LABELS.length;
            changed();
        });
        rows.addView(row("Scale", scaleButton));

        // Pattern (GBA DS "Shader"): tap cycles the choices.
        patternButton = makeButton("");
        patternButton.setOnClickListener(v -> {
            FxSettings.pattern = (FxSettings.pattern + 1) % FxSettings.SHADER_LABELS.length;
            changed();
        });
        rows.addView(row("Pattern", patternButton));

        // Pattern strength: 0..100 in steps of 5.
        LinearLayout strengthRow = rowShell("Pattern strength");
        strengthSeek = new SeekBar(this);
        strengthSeek.setMax(20);
        strengthSeek.setProgress(FxSettings.strength / 5);
        strengthSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser)
                    return;
                FxSettings.strength = progress * 5;
                changed();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        strengthRow.addView(strengthSeek, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        strengthValue = valueLabel();
        strengthRow.addView(strengthValue);
        rows.addView(strengthRow);

        // Color correction: tap toggles.
        ccButton = makeButton("");
        ccButton.setOnClickListener(v -> {
            FxSettings.colorCorrection = !FxSettings.colorCorrection;
            changed();
        });
        rows.addView(row("Colors", ccButton));

        // LCD ghosting: On/Off toggle (On = GBA DS's Light blend).
        ghostButton = makeButton("");
        ghostButton.setOnClickListener(v -> {
            FxSettings.ghosting = FxSettings.ghosting == FxSettings.GH_OFF
                    ? FxSettings.GH_LIGHT : FxSettings.GH_OFF;
            changed();
        });
        rows.addView(row("Ghosting", ghostButton));

        // Ghosting strength: 0..95 in steps of 5 (95 cap so the
        // trail always converges).
        LinearLayout ghostRow = rowShell("Ghost strength");
        ghostSeek = new SeekBar(this);
        ghostSeek.setMax(19);
        ghostSeek.setProgress(FxSettings.ghostStrength / 5);
        ghostSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser)
                    return;
                FxSettings.ghostStrength = progress * 5;
                changed();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) { }
        });
        ghostRow.addView(ghostSeek, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        ghostValue = valueLabel();
        ghostRow.addView(ghostValue);
        rows.addView(ghostRow);

        // Scaling filter: tap cycles Sharp / Smooth / Scale2x /
        // Scale4x / hq2x / MMPX / xBR-lv2 / xBR-lv3 / OmniScale.
        filterButton = makeButton("");
        filterButton.setOnClickListener(v -> {
            FxSettings.filter = (FxSettings.filter + 1) % FxSettings.FILTER_LABELS.length;
            changed();
        });
        rows.addView(row("Scaling filter", filterButton));

        ScrollView scroll = new ScrollView(this);
        scroll.addView(rows);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
    }

    private LinearLayout rowShell(String labelText) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        r.setLayoutParams(lp);
        TextView label = new TextView(this);
        label.setText(labelText);
        label.setTextColor(0xFFDDDDDD);
        label.setTextSize(15);
        label.setMinWidth(dp(130));
        r.addView(label);
        return r;
    }

    private LinearLayout row(String labelText, Button control) {
        LinearLayout r = rowShell(labelText);
        r.addView(control, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        return r;
    }

    private TextView valueLabel() {
        TextView t = new TextView(this);
        t.setTextColor(Color.WHITE);
        t.setTextSize(15);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(52));
        return t;
    }

    /** A control changed a setting: persist it, then re-label. */
    private void changed() {
        FxSettings.save(this);
        refreshLabels();
    }

    private void refreshLabels() {
        scaleButton.setText("Scale: " + FxSettings.SCALE_LABELS[FxSettings.scaleMode]);
        patternButton.setText("Pattern: " + FxSettings.SHADER_LABELS[FxSettings.pattern]);
        strengthValue.setText(FxSettings.strength + "%");
        if (strengthSeek.getProgress() != FxSettings.strength / 5)
            strengthSeek.setProgress(FxSettings.strength / 5);
        ccButton.setText("Color correction: " + (FxSettings.colorCorrection ? "On" : "Off"));
        ghostButton.setText("LCD ghosting: "
                + (FxSettings.ghosting != FxSettings.GH_OFF ? "On" : "Off"));
        ghostValue.setText(FxSettings.ghostStrength + "%");
        if (ghostSeek.getProgress() != FxSettings.ghostStrength / 5)
            ghostSeek.setProgress(FxSettings.ghostStrength / 5);
        ghostSeek.setEnabled(FxSettings.ghosting != FxSettings.GH_OFF);
        filterButton.setText("Scaling filter: " + FxSettings.FILTER_LABELS[FxSettings.filter]);
    }

    private void pumpFrame() {
        if (FxSettings.generation != seenGeneration) {
            seenGeneration = FxSettings.generation;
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
}
