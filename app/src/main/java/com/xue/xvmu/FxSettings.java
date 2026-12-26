package com.xue.xvmu;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * XVMU v2: the VMU Screen effect settings, ported from XD's
 * VmuPresentation (which ported them from GBA DS). Same option
 * ids, labels, defaults and persistence semantics as XD's panel;
 * the state lives here as process-wide statics so MainActivity's
 * renderer and the dedicated Screen Settings menu edit one copy.
 *
 * Ids must stay in VmuGlRenderer's order — its FILTER_*, SH_* and
 * SCALE_* constants index the same tables.
 */
public final class FxSettings {
    private FxSettings() {
    }

    private static final String PREFS_NAME = "xvmu_screen";
    private static final String KEY_PATTERN = "pattern";
    private static final String KEY_STRENGTH = "pattern_strength";
    private static final String KEY_COLOR_CORRECTION = "color_correction";
    private static final String KEY_GHOSTING = "ghosting";
    private static final String KEY_GHOST_STRENGTH = "ghost_strength";
    private static final String KEY_FILTER = "scaling_filter";
    private static final String KEY_SCALE_MODE = "scale_mode";

    // GBA DS src/config.h patterns: SH_OFF, SH_GRID, SH_SCANLINES,
    // SH_SOFT, SH_SUB_LIGHT, SH_SUB, SH_SUB_STRONG.
    static final int SH_OFF = 0;
    static final int SH_GRID = 1;
    static final int SH_SCANLINES = 2;
    static final int SH_SOFT = 3;
    static final int SH_SUB_LIGHT = 4;
    static final int SH_SUB = 5;
    static final int SH_SUB_STRONG = 6;
    static final String[] SHADER_LABELS = {
            "Off", "LCD Grid", "Scanlines", "Soft Cells",
            "Subpixels (Light)", "Subpixels", "Subpixels (Strong)" };

    // GBA DS ghost modes; the setting is an On/Off toggle, On =
    // GH_LIGHT (XD follows the same mapping).
    static final int GH_OFF = 0;
    static final int GH_LIGHT = 1;

    // GBA DS src/config.h scaling filters, in its order. "Sharp" is
    // the label Xue read as "Sharpen".
    static final int FILTER_SHARP = 0;
    static final int FILTER_SMOOTH = 1;
    static final int FILTER_SCALE2X = 2;
    static final int FILTER_SCALE4X = 3;
    static final int FILTER_HQ2X = 4;
    static final int FILTER_MMPX = 5;
    static final int FILTER_XBR_LV2 = 6;
    static final int FILTER_XBR_LV3 = 7;
    static final int FILTER_OMNISCALE = 8;
    static final String[] FILTER_LABELS = {
            "Sharp", "Smooth", "Scale2x", "Scale4x", "hq2x", "MMPX",
            "xBR-lv2", "xBR-lv3", "OmniScale" };

    // GBA DS scale modes (fit_rect_at): integer, fit, zoom,
    // stretch, edges.
    static final int SCALE_INTEGER = 0;
    static final int SCALE_FIT = 1;
    static final int SCALE_ZOOM = 2;
    static final int SCALE_STRETCH = 3;
    static final int SCALE_EDGES = 4;
    static final String[] SCALE_LABELS = {
            "Pixel Perfect", "Full Width", "Zoom", "Stretch", "Edge Stretch" };

    // GBA DS src/ui.c subpixel presets: { other, gap, row } for
    // Subpixels (Light), Subpixels, Subpixels (Strong), and the
    // matching color-correction gains.
    static final float[][] SUB_PRESETS = {
            { 0.80f, 0.80f, 0.92f },
            { 0.62f, 0.65f, 0.85f },
            { 0.45f, 0.50f, 0.75f } };
    static final int[] SUB_GAINS = { 112, 125, 140 };

    // Defaults follow XD / GBA DS: pattern LCD Grid so the retro
    // LCD look is on out of the box, strength 35, color correction
    // off, ghosting off, Sharp, Full Width.
    static int pattern = SH_GRID;
    static int strength = 35; // 0..100 step 5
    static boolean colorCorrection = false;
    static int ghosting = GH_OFF;
    static int ghostStrength = 50; // 0..95 step 5
    static int filter = FILTER_SHARP;
    static int scaleMode = SCALE_FIT;

    /** Bumped on every change; render loops watch it to restart
     * the ghosting blend from the current frame, as XD does. */
    static int generation = 0;

    private static boolean loaded = false;

    static void load(Context ctx) {
        if (loaded)
            return;
        loaded = true;
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        pattern = clamp(prefs.getInt(KEY_PATTERN, SH_GRID), SH_OFF, SH_SUB_STRONG);
        strength = clamp(prefs.getInt(KEY_STRENGTH, 35), 0, 100);
        colorCorrection = prefs.getBoolean(KEY_COLOR_CORRECTION, false);
        ghosting = prefs.getInt(KEY_GHOSTING, GH_OFF) != GH_OFF ? GH_LIGHT : GH_OFF;
        ghostStrength = clamp(prefs.getInt(KEY_GHOST_STRENGTH, 50), 0, 95);
        filter = clamp(prefs.getInt(KEY_FILTER, FILTER_SHARP), FILTER_SHARP, FILTER_OMNISCALE);
        scaleMode = clamp(prefs.getInt(KEY_SCALE_MODE, SCALE_FIT), SCALE_INTEGER, SCALE_EDGES);
    }

    static void save(Context ctx) {
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit()
                .putInt(KEY_PATTERN, pattern)
                .putInt(KEY_STRENGTH, strength)
                .putBoolean(KEY_COLOR_CORRECTION, colorCorrection)
                .putInt(KEY_GHOSTING, ghosting)
                .putInt(KEY_GHOST_STRENGTH, ghostStrength)
                .putInt(KEY_FILTER, filter)
                .putInt(KEY_SCALE_MODE, scaleMode)
                .apply();
        generation++;
    }

    static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** The current settings as the GL renderer's snapshot. */
    static VmuGlRenderer.Fx snapshot() {
        VmuGlRenderer.Fx f = new VmuGlRenderer.Fx();
        f.pattern = pattern;
        f.strength = strength;
        f.filter = filter;
        f.scaleMode = scaleMode;
        if (pattern >= SH_SUB_LIGHT && pattern <= SH_SUB_STRONG) {
            float[] preset = SUB_PRESETS[pattern - SH_SUB_LIGHT];
            f.subOther = preset[0];
            f.subGap = preset[1];
            f.subRow = preset[2];
        }
        return f;
    }
}
