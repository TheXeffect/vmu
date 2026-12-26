package com.xue.xvmu;

/**
 * XVMU v2: the CPU stages of XD's VMU screen effects pipeline,
 * ported from VmuPresentation (which ported them from GBA DS):
 * recolor the raw snapshot to the LCD palette, LCD ghosting at
 * the source's 48x32 (GBA DS ghost_frame), then color correction
 * by its 5-bit LUT (GBA DS cc_build / cc_key). The result is what
 * VmuGlRenderer uploads: already ghosted, corrected, row 0 = top.
 *
 * The raw snapshot follows the libevmu convention copyPixels
 * returns: white (0xFFFFFFFF) = pixel on.
 */
public final class FxPipeline {
    // XD's LCD palette (VmuPresentation LCD_ON / LCD_OFF).
    static final int LCD_ON = 0xFF2B3326;
    static final int LCD_OFF = 0xFF9EAA87;

    private static final int N = 48 * 32;

    private final int[] srcColor = new int[N];
    private final int[] ghostPrev = new int[N];
    private final int[] ghostPrev2 = new int[N];
    private final int[] ghostOut = new int[N];
    private boolean ghostHave = false;
    private boolean settling = false;

    private int[] ccLut;
    private int ccLutMode = -1;
    private int ccLutGain = -1;
    private boolean ccActive = false;
    private final int[] ccFrame = new int[N];

    /** Restart the ghosting blend from the next frame (XD does
     * this on every settings change). */
    void resetGhost() {
        ghostHave = false;
        settling = false;
    }

    /** True while a ghosting trail is still converging, so the
     * caller keeps re-processing the same source frame. */
    boolean isSettling() {
        return settling;
    }

    /** Run one frame through the CPU stages. The returned array is
     * internal scratch — copy it if it must outlive the next call
     * (VmuGlRenderer.setFrame copies under its own lock). */
    int[] process(int[] raw) {
        for (int i = 0; i < N; i++)
            srcColor[i] = (raw[i] & 0x00FFFFFF) != 0 ? LCD_ON : LCD_OFF;

        int[] frame = ghostStep(srcColor);

        refreshCc();
        if (ccActive) {
            for (int i = 0; i < frame.length; i++)
                ccFrame[i] = colorCorrect(frame[i]);
            frame = ccFrame;
        }
        return frame;
    }

    // ------------------------------------------------------------------
    // LCD ghosting, ported from GBA DS src/game.c ghost_frame()
    // (via XD's VmuPresentation.ghostStep). The settings UI only
    // exposes Off / Light; Smart and Strong stay for parity with
    // the port, as in XD.
    // ------------------------------------------------------------------
    private int[] ghostStep(int[] fb) {
        if (FxSettings.ghosting == FxSettings.GH_OFF) {
            ghostHave = false;
            settling = false;
            return fb;
        }
        if (!ghostHave) {
            System.arraycopy(fb, 0, ghostPrev, 0, fb.length);
            System.arraycopy(fb, 0, ghostPrev2, 0, fb.length);
            System.arraycopy(fb, 0, ghostOut, 0, fb.length);
            ghostHave = true;
            settling = false;
            return ghostOut;
        }
        boolean isSettling = false;
        for (int i = 0; i < fb.length; i++) {
            int a = fb[i], b = ghostPrev[i];
            // GH_LIGHT (the only mode the toggle selects): weighted
            // trail — ghostStrength percent of the previous frame
            // lingers. At 50 this is GBA DS's Light blend exactly
            // (the rounded-up average of each byte, via the bit
            // trick); other weights use the general per-channel
            // form, which reduces to the same values at 50.
            int t = FxSettings.ghostStrength;
            if (t == 50) {
                ghostOut[i] = (a | b) - (((a ^ b) & 0xFEFEFEFE) >>> 1);
            } else if (t <= 0) {
                ghostOut[i] = a;
            } else if (t >= 100) {
                ghostOut[i] = b;
            } else {
                int r = a & 0xFF000000;
                for (int s = 0; s < 24; s += 8) {
                    int cur = (a >>> s) & 255, was = (b >>> s) & 255;
                    r |= ((cur * (100 - t) + was * t + 50) / 100) << s;
                }
                ghostOut[i] = r;
            }
            if (ghostOut[i] != a)
                isSettling = true;
            ghostPrev2[i] = b;
            ghostPrev[i] = a;
        }
        settling = isSettling;
        return ghostOut;
    }

    // ------------------------------------------------------------------
    // Color correction, ported from GBA DS src/ui.c cc_build()
    // (GBA mode only) via XD's VmuPresentation: mGBA's GBA Color
    // shader as mGBA runs it by default — each channel to the
    // power 2.5 (target gamma 2.0 + the 0.5 darken), times
    // luminance 0.93, through the colour matrix, back to the
    // power 1/2.0 — plus the subpixel presets' hue-preserving
    // brightening (gain). Indexed by the 5-bit colour each 8-bit
    // channel came from (cc_key), 32768 entries. Channel order in
    // the packed ints matches upstream: blue in the low byte.
    // ------------------------------------------------------------------
    private void buildCcLut(int mode, int gain) {
        boolean cc = mode != 0;
        final double[][] gbaM = {
                { 0.80, 0.275, -0.075 },
                { 0.135, 0.64, 0.225 },
                { 0.195, 0.155, 0.65 } };
        final double gam = 2.0, lum = 0.93, dark = 0.5;
        if (ccLut == null)
            ccLut = new int[32768];
        for (int c = 0; c < 32768; c++) {
            double[] in = new double[3];
            for (int k = 0; k < 3; k++) {
                int v5 = (c >> (k * 5)) & 31;
                double v = ((v5 << 3) | (v5 >> 2)) / 255.0;
                if (cc)
                    v = Math.pow(v, gam + dark) * lum;
                in[k] = v < 0 ? 0 : v > 1 ? 1 : v;
            }
            double[] o = new double[3];
            double top = 0;
            for (int k = 0; k < 3; k++) {
                double v = cc ? gbaM[k][0] * in[0] + gbaM[k][1] * in[1] + gbaM[k][2] * in[2] : in[k];
                v = v < 0 ? 0 : v > 1 ? 1 : v;
                o[k] = cc ? Math.pow(v, 1.0 / gam) : v;
                if (o[k] > top)
                    top = o[k];
            }
            // Brightened (a pattern's stripes darken it again), all
            // three channels alike so the colour keeps its hue.
            double f = gain / 100.0;
            if (top > 0 && f * top > 1)
                f = Math.max(1.0, 1.0 / top);
            int out = 0;
            for (int k = 0; k < 3; k++) {
                int b = (int) (o[k] * f * 255.0 + 0.5);
                out |= (b > 255 ? 255 : b) << (k * 8);
            }
            ccLut[c] = out;
        }
        ccLutMode = mode;
        ccLutGain = gain;
    }

    /** GBA DS src/ui.c cc_refresh() + ui_color_correct(). */
    private void refreshCc() {
        int gain = FxSettings.pattern >= FxSettings.SH_SUB_LIGHT
                ? FxSettings.SUB_GAINS[FxSettings.pattern - FxSettings.SH_SUB_LIGHT] : 100;
        int mode = FxSettings.colorCorrection ? 1 : 0;
        ccActive = mode != 0 || gain != 100;
        if (ccActive && (ccLut == null || ccLutMode != mode || ccLutGain != gain))
            buildCcLut(mode, gain);
    }

    private int colorCorrect(int p) {
        int key = (p >> 3 & 31) | (p >> 11 & 31) << 5 | (p >> 19 & 31) << 10;
        return ccLut[key] | (p & 0xFF000000);
    }
}
