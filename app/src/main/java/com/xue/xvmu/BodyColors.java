package com.xue.xvmu;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * XVMU body colorways: the twelve approved designs (Xue's
 * frozen design, 2026-12-27). Every colorway is a recolor of
 * the one CLEAR master: same shell shape, same Retroid D-pad
 * geometry, same button layout \u2014 only the palette changes.
 * The color picked here applies to BOTH the app UI and the
 * home-screen widget (they must look identical).
 *
 * vc9 (1.8): the palette is no longer hand-picked in code.
 * Every value below was SAMPLED from Xue's approved design
 * renders in ~/workspace/xvmu-designs/ (median of the shell
 * rim / button / pill / D-pad areas of each render), so the
 * app matches the art instead of drifting from it \u2014 1.7's
 * hand-drawn Yellow, for example, came out pale lemon where
 * the art is a rich gold. Derived shades (gradient ends,
 * edges, groove marks) are computed from the sampled colors
 * by fixed ratios. ONE exception: Clear. Its shell is
 * transparent, so rim sampling just measures the dark
 * backdrop behind the plastic (#625d63 / #3a3742); using
 * those as a tint would turn Clear into a grey shell, so
 * Clear keeps the near-transparent frosted tint of the
 * master, as in 1.7.
 *
 * Families:
 *  - Translucent (0\u20134): Clear, Smoky Purple, Smoke Grey,
 *    Smoke Black, Green Clear. The shell is see-through:
 *    fake internal hardware (PCB, chips, battery \u2014 drawn
 *    by VmuArt) shows through the tint. Buttons are tinted
 *    glass with light labels. The D-pad is SOLID on every
 *    translucent.
 *  - Solids (5\u201310): Off-White, Red, Green, Yellow, Blue,
 *    Purple. Opaque glossy plastic.
 *  - Special (11): White RGB \u2014 white body, Load YELLOW /
 *    Save GREEN / Link BLUE / Screen PURPLE (the colored
 *    top row stays), dark labels. vc15 (1.14): on 5 and
 *    11 the D-pad + A + B are WHITE and PAUSE is grey \u2014
 *    see the vc15 note on PAUSE_BG below. vc16 (1.15):
 *    the top row is white on 5 and 11 too \u2014 see the
 *    vc16 notes on BTN_LIGHT and TOP_RGB_*.
 *
 * No screws anywhere, on any colorway.
 *
 * The choice persists in the "xvmu" SharedPreferences file
 * under "body_color" (same key as vc6/vc7). vc9 adds a
 * one-time migration: 1.6 stored an index into its NINE-color
 * list, 1.7+ uses the TWELVE-color list below, so an old
 * stored index landed on the wrong color (a 1.6 Off-white
 * Cream pick opened as Clear in 1.7). load() maps a pre-1.7
 * value to the same color in the new list, once, and marks
 * it done under "body_color_src".
 */
public final class BodyColors {
    public static final String PREFS = "xvmu";
    public static final String KEY = "body_color";
    private static final String KEY_SRC = "body_color_src";
    private static final int SRC_CURRENT = 2;

    public static final int CLEAR = 0;
    public static final int SMOKY_PURPLE = 1;
    public static final int SMOKE_GREY = 2;
    public static final int SMOKE_BLACK = 3;
    public static final int GREEN_CLEAR = 4;
    public static final int OFF_WHITE = 5;
    public static final int RED = 6;
    public static final int GREEN = 7;
    public static final int YELLOW = 8;
    public static final int BLUE = 9;
    public static final int PURPLE = 10;
    public static final int WHITE_RGB = 11;

    public static final String[] NAMES = {
            "Clear",
            "Smoky Purple",
            "Smoke Grey",
            "Smoke Black",
            "Green Clear",
            "Off-White",
            "Red",
            "Green",
            "Yellow",
            "Blue",
            "Purple",
            "White RGB",
    };

    /** See-through shells show the drawn hardware inside. */
    public static final boolean[] TRANSLUCENT = {
            true, true, true, true, true,
            false, false, false, false, false, false, false,
    };

    /** 1.6 (nine colors) index -> 1.7+ (twelve colors) index,
     * same color: 0 Off-white Cream->Off-White, 1 Translucent
     * Smoke->Smoke Grey, 2 Solid Black->Smoke Black,
     * 3 Translucent Blue->Blue, 4 Blue->Blue, 5 Green->Green,
     * 6 Yellow->Yellow, 7 Red->Red, 8 Purple->Purple. */
    private static final int[] MAP_FROM_1_6 = {5, 2, 3, 9, 9, 7, 8, 6, 10};

    /** Shell gradient, top-left (carries alpha on translucents).
     * Sampled from the top rim of each design render.
     * vc11: indices 5 (Off-White) and 11 (White RGB) are NOT
     * the sampled values — see the vc11 note on MID below. */
public static final int[] LIGHT = {
            0xd9ffffff,
            0xd9493951,
            0xd92f2d33,
            0xd9242326,
            0xd913562f,
            0xffffffff,
            0xffaa151b,
            0xff2f904a,
            0xfffbb607,
            0xff023596,
            0xff68429e,
            0xffffffff,
    };

    /** Shell gradient, bottom-right. Sampled from the
     * bottom rim of each render (except 5 and 11, vc11). */
public static final int[] DARK = {
            0xbccfd6da,
            0xbf2d2035,
            0xbf17161a,
            0xbf111013,
            0xbf113718,
            0xffd9d9de,
            0xff890003,
            0xff096e34,
            0xffd08101,
            0xff022171,
            0xff47167a,
            0xffd9d9de,
    };

    /** Shell gradient mid-stop (used at 50% between LIGHT
     * and DARK). For every colorway except 5 and 11 this is
     * the exact per-channel midpoint of LIGHT and DARK, so
     * the three-stop gradient renders identically to the
     * old two-stop one.
     * vc11 (1.10): the sampled Off-White and White RGB
     * shells rendered warm CREAM (#e9ded1 / #e9dfd1) and
     * the owner called it out — "it's not white, that
     * needs to be fixed." Those two shells are now TRUE
     * white: LIGHT #ffffff, MID near-white #f4f4f6, DARK
     * a clean neutral light grey #d9d9de with no warm /
     * beige tint, and their EDGE (below) is a neutral
     * grey deepened from that DARK instead of the old
     * warm beige. Their BUTTONS were unchanged in vc11;
     * vc15 (1.14) later made the D-pad + A/B white and
     * PAUSE grey on 5 and 11 — see the vc15 note on
     * PAUSE_BG. */
public static final int[] MID = {
            0xcae7eaec,
            0xcc3b2c43,
            0xcc232126,
            0xcc1a191c,
            0xcc124623,
            0xfff4f4f6,
            0xff990a0f,
            0xff1c7f3f,
            0xffe59b04,
            0xff022b83,
            0xff572c8c,
            0xfff4f4f6,
    };

    /** Shell 1dp outline (sampled shell dark, deepened;
     * neutral grey on 5 and 11 since vc11). */
public static final int[] EDGE = {
            0xff8d979f,
            0xff261b2d,
            0xff141316,
            0xff0e0e10,
            0xff0e2f14,
            0xff77777a,
            0xff550002,
            0xff064420,
            0xff815001,
            0xff011446,
            0xff2c0e4c,
            0xff77777a,
    };

    /** Top-row button gradient light (Load/Save/Link/Screen
     * share one color except on White RGB, see TOP_RGB_*).
     * Sampled from the button faces in the renders.
     * vc16 (1.15): on 5 (Off-White) and 11 (White RGB) the
     * top row is WHITE too — #ffffff light / #c9c9ce dark,
     * the same white-button pairing vc15 used for the
     * D-pad + A/B. The owner tested 1.14 and reported
     * "the four buttons aren't even white": vc15 had
     * whitened only the D-pad + A/B and left the top row
     * sampled. On 11 the TOP_RGB_* colors are white now
     * as well (see below). */
public static final int[] BTN_LIGHT = {
            0xc24a525c,
            0xc23c2e48,
            0xc2252527,
            0xc21c1c1f,
            0xc21d5534,
            0xffffffff,
            0xff92070c,
            0xff046932,
            0xfff29a01,
            0xff022175,
            0xff511983,
            0xffffffff,
    };

    /** Top-row button gradient dark (white #c9c9ce on
     * 5 and 11 since vc16, see BTN_LIGHT). */
public static final int[] BTN_DARK = {
            0xc222262e,
            0xc22b1e32,
            0xc2161519,
            0xc2100f12,
            0xc2103417,
            0xffc9c9ce,
            0xff680509,
            0xff034a23,
            0xffac6d01,
            0xff021753,
            0xff3a125d,
            0xffc9c9ce,
    };

    /** Top-row button label color (matches the renders:
     * white labels, dark on the cream/yellow-family picks). */
public static final int[] BTN_TEXT = {
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xff2c3136,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xff222222,
    };

    /** White RGB only: per-button top-row colors, in row
     * order Load / Save / Link / Screen \u2014 originally
     * sampled from the render (yellow / green / blue /
     * purple), light then dark per button.
     * vc16 (1.15): all four are WHITE #ffffff now, light
     * AND dark, so the whole top row renders white like
     * the rest of the buttons on this shell (see the
     * vc16 note on BTN_LIGHT). */
public static final int[] TOP_RGB_LIGHT = {
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
    };

public static final int[] TOP_RGB_DARK = {
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
    };

    /** Pause pill background (sampled from the pill in
     * each render).
     * vc15 (1.14): on the two white shells (5 Off-White,
     * 11 White RGB) the owner asked for the buttons to
     * be white too — in 1.10 only the shells went true
     * white, so the buttons kept their sampled beige /
     * grey (and White RGB's red A / blue B) and "the
     * white one" still didn't look white. On 5 and 11:
     * PAUSE_BG is now a clear mid grey #8e8e93, and
     * DPAD_*, A_* and B_* (below) are #ffffff with the
     * gradient dark dropped to light grey #c9c9ce, so
     * the white buttons still read against the white
     * shell. Top-row buttons were NOT changed in vc15
     * (White RGB kept its colored Load/Save/Link/Screen;
     * Off-White kept its sampled top row) \u2014 vc16 (1.15)
     * whitened the top row on 5 and 11 as well. The dark
     * label colors (PAUSE_TEXT / AB_TEXT / DPAD_MARK)
     * are unchanged — they read fine on white/grey.
     * This palette is the single source for BOTH the
     * app body (MainActivity + VmuArt) and the widget
     * bitmap (VmuArt.renderWidget), so both change
     * together. */
public static final int[] PAUSE_BG = {
            0xd9eef1f4,
            0xc22b1e32,
            0xc2161519,
            0xc2100f12,
            0xc2103417,
            0xff8e8e93,
            0xff830005,
            0xff015b24,
            0xffe19000,
            0xff002079,
            0xff47176b,
            0xff8e8e93,
    };

    /** Pause pill label color. */
public static final int[] PAUSE_TEXT = {
            0xff2c3136,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xff2c3136,
            0xffffffff,
            0xffffffff,
            0xff2c3136,
            0xffffffff,
            0xffffffff,
            0xff2c3136,
    };

    /** D-pad gradient light. The D-pad is SOLID on every
     * shell. Sampled from the pad in each render. */
public static final int[] DPAD_LIGHT = {
            0xfff4f7f9,
            0xff5b4c6a,
            0xff302e32,
            0xff242326,
            0xff016237,
            0xffffffff,
            0xff840106,
            0xff015e23,
            0xffe59600,
            0xff001b71,
            0xff40136a,
            0xffffffff,
    };

    /** D-pad gradient dark. */
public static final int[] DPAD_DARK = {
            0xffc3cad1,
            0xff443950,
            0xff242226,
            0xff1b1a1c,
            0xff014a29,
            0xffc9c9ce,
            0xff670105,
            0xff01491b,
            0xffb37500,
            0xff001558,
            0xff320f53,
            0xffc9c9ce,
    };

    /** D-pad arrows + X-groove color. */
public static final int[] DPAD_MARK = {
            0xff7d868f,
            0xff2e2635,
            0xff6a696b,
            0xff616163,
            0xff00311c,
            0xff625c54,
            0xffa6484c,
            0xff488b61,
            0xff724b00,
            0xff475b99,
            0xff755594,
            0xff595653,
    };

    /** A button gradient light / dark (sampled). */
public static final int[] A_LIGHT = {
            0xd9f4f7f9,
            0xc23c2e48,
            0xc2252527,
            0xc21c1c1f,
            0xc21d5534,
            0xffffffff,
            0xffa21b20,
            0xff116332,
            0xffe89800,
            0xff0a3396,
            0xff53247c,
            0xffffffff,
    };

public static final int[] A_DARK = {
            0xbccfd6da,
            0xc22b1e32,
            0xc2161519,
            0xc2100f12,
            0xc2103417,
            0xffc9c9ce,
            0xff7e1519,
            0xff0d4d27,
            0xffb57700,
            0xff082875,
            0xff411c61,
            0xffc9c9ce,
    };

    /** B button gradient light / dark (sampled). */
public static final int[] B_LIGHT = {
            0xd9f4f7f9,
            0xc23c2e48,
            0xc2252527,
            0xc21c1c1f,
            0xc21d5534,
            0xffffffff,
            0xffa0171d,
            0xff05612e,
            0xffe69700,
            0xff012b8b,
            0xff481a73,
            0xffffffff,
    };

public static final int[] B_DARK = {
            0xbccfd6da,
            0xc22b1e32,
            0xc2161519,
            0xc2100f12,
            0xc2103417,
            0xffc9c9ce,
            0xff7d1217,
            0xff044c24,
            0xffb37600,
            0xff01226c,
            0xff38145a,
            0xffc9c9ce,
    };

    /** A/B letter color. */
public static final int[] AB_TEXT = {
            0xff2c3136,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xffffffff,
            0xff2c3136,
            0xffffffff,
            0xffffffff,
            0xff2c3136,
            0xffffffff,
            0xffffffff,
            0xff1a1a2e,
    };


    private BodyColors() { }

    public static int load(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int i = p.getInt(KEY, 0);
        if (p.getInt(KEY_SRC, 0) != SRC_CURRENT) {
            // One-time: a value stored by 1.6 (or carried into
            // 1.7 untouched) indexes the old nine-color list.
            // Map it to the same color in the twelve-color
            // list so the owner's pick survives the upgrade.
            if (i >= 0 && i < MAP_FROM_1_6.length)
                i = MAP_FROM_1_6[i];
            p.edit().putInt(KEY, i).putInt(KEY_SRC, SRC_CURRENT).apply();
        }
        return (i >= 0 && i < NAMES.length) ? i : 0;
    }

    public static void save(Context c, int i) {
        if (i < 0 || i >= NAMES.length)
            return;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY, i).putInt(KEY_SRC, SRC_CURRENT).apply();
    }

    /** Top-row gradient light for button slot (0=Load..3=Screen). */
    public static int topLight(int colorway, int slot) {
        return colorway == WHITE_RGB ? TOP_RGB_LIGHT[slot] : BTN_LIGHT[colorway];
    }

    /** Top-row gradient dark for button slot (0=Load..3=Screen). */
    public static int topDark(int colorway, int slot) {
        return colorway == WHITE_RGB ? TOP_RGB_DARK[slot] : BTN_DARK[colorway];
    }
}
