package com.xue.xvmu;

import android.content.Context;

/**
 * XVMU vc8 (1.7): the twelve approved body colorways (Xue's
 * frozen design, 2026-12-27). Every colorway is a recolor of the
 * one CLEAR master: same shell shape, same Retroid D-pad
 * geometry, same button layout — only the palette changes. The
 * color picked here applies to BOTH the app UI and the
 * home-screen widget (they must look identical).
 *
 * Families:
 *  - Translucent (0–4): Clear, Smoky Purple, Smoke Grey, Smoke
 *    Black, Green Clear. The shell is see-through: fake internal
 *    hardware (PCB, chips, battery — drawn by VmuArt) shows
 *    through the tint. Buttons are clear-dark glass with light
 *    labels (Clear itself keeps its frosted-light Pause and
 *    frosted A/B from the master art). The D-pad is SOLID on
 *    every translucent — a real D-pad sits on a post, so you
 *    never see the board through it.
 *  - Solids (5–10): Off-White, Red, Green, Yellow, Blue, Purple.
 *    Opaque glossy plastic; buttons and D-pad a slightly darker
 *    shade of the shell. No bottom square/panel.
 *  - Special (11): White RGB — white body, Load YELLOW / Save
 *    GREEN / Link BLUE / Screen PURPLE, PAUSE cream, A red,
 *    B blue, D-pad light gray.
 *
 * No screws anywhere, on any colorway.
 *
 * The choice persists in the "xvmu" SharedPreferences file under
 * "body_color" (same key as vc6/vc7).
 */
public final class BodyColors {
    public static final String PREFS = "xvmu";
    public static final String KEY = "body_color";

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

    /** Shell gradient, top-left (carries alpha on translucents). */
    public static final int[] LIGHT = {
            0xd9ffffff, // Clear — near-clear sheen
            0xd9b3a6cc, // Smoky Purple (dusky, muted)
            0xd9bcc4cd, // Smoke Grey
            0xd96a7078, // Smoke Black
            0xd9bfe6c6, // Green Clear
            0xfffcfcfa, // Off-White
            0xffe05252, // Red
            0xff58b368, // Green
            0xffffe066, // Yellow
            0xff4f83cc, // Blue
            0xff9b6dd6, // Purple
            0xfffcfcfa, // White RGB (off-white body)
    };

    /** Shell gradient, bottom-right. */
    public static final int[] DARK = {
            0xbccfd6da, // Clear
            0xbf6a5580, // Smoky Purple
            0xbf5f6871, // Smoke Grey
            0xcc14161a, // Smoke Black
            0xbf4e7d5a, // Green Clear
            0xffc7d1da, // Off-White
            0xffb02a30, // Red
            0xff2e7d46, // Green
            0xfff2b705, // Yellow
            0xff2b4f9e, // Blue
            0xff5e35a8, // Purple
            0xffc7d1da, // White RGB
    };

    /** Shell 1dp outline. */
    public static final int[] EDGE = {
            0xff8d979f, // Clear
            0xff4a3a5c, // Smoky Purple
            0xff3a4249, // Smoke Grey
            0xff000000, // Smoke Black
            0xff2e5638, // Green Clear
            0xffa4acb8, // Off-White
            0xff7c1d22, // Red
            0xff1e5631, // Green
            0xffb8860b, // Yellow
            0xff1c3f6e, // Blue
            0xff45267c, // Purple
            0xffa4acb8, // White RGB
    };

    /** Top-row button gradient light (Load/Save/Link/Screen share
     * one color except on White RGB, see TOP_RGB_*). */
    public static final int[] BTN_LIGHT = {
            0xc24a525c, // Clear — clear-dark glass
            0xc24a4258, // Smoky Purple
            0xc23c434c, // Smoke Grey
            0xc22c3036, // Smoke Black
            0xc23c5044, // Green Clear
            0xffe9eef3, // Off-White — darker cream
            0xffc22e33, // Red — deeper red
            0xff3f9e58, // Green — deeper green
            0xfff5c61d, // Yellow — deeper golden
            0xff3a6ab5, // Blue — deeper blue
            0xff7f4cc0, // Purple — deeper purple
            0xfffcfcfa, // White RGB — unused (per-button colors)
    };

    /** Top-row button gradient dark. */
    public static final int[] BTN_DARK = {
            0xc222262e, // Clear — dark glass
            0xc2282233, // Smoky Purple
            0xc21e2226, // Smoke Grey
            0xc2101113, // Smoke Black
            0xc21e3324, // Green Clear
            0xffb9c4cf, // Off-White
            0xff8e1f24, // Red
            0xff256b39, // Green
            0xffd99a06, // Yellow
            0xff4a2a85, // Blue
            0xff4a2a85, // Purple
            0xffc7d1da, // White RGB — unused
    };

    /** Top-row button label color. */
    public static final int[] BTN_TEXT = {
            0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff,
            0xff36455c, // Off-White — dark text on cream
            0xffffffff, // Red
            0xffffffff, // Green
            0xff4a3800, // Yellow — dark text on gold
            0xffffffff, // Blue
            0xffffffff, // Purple
            0xff222222, // White RGB
    };

    /** White RGB only: per-button top-row colors, in row order
     * Load / Save / Link / Screen — light then dark per button. */
    public static final int[] TOP_RGB_LIGHT = {
            0xffffe066, // Load — yellow
            0xff58d368, // Save — green
            0xff4f83cc, // Link — blue
            0xffb07fe0, // Screen — purple
    };
    public static final int[] TOP_RGB_DARK = {
            0xfff2b705,
            0xff2e9e46,
            0xff2b4f9e,
            0xff7f4cc0,
    };

    /** Pause pill background (single color, pill). */
    public static final int[] PAUSE_BG = {
            0xd9eef1f4, // Clear — frosted light (master art)
            0xc22c2733, // Smoky Purple — clear-dark glass
            0xc2262a2e, // Smoke Grey
            0xc2141517, // Smoke Black
            0xc224362a, // Green Clear
            0xffd5dde4, // Off-White — darker cream
            0xffa32429, // Red
            0xff2f8a48, // Green
            0xffeab308, // Yellow
            0xff2f5da8, // Blue
            0xff6d3fb3, // Purple
            0xfff3ead8, // White RGB — cream
    };

    /** Pause pill label color. */
    public static final int[] PAUSE_TEXT = {
            0xff2c3136, // Clear — dark on frosted
            0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff,
            0xff36455c, // Off-White
            0xffffffff, // Red
            0xffffffff, // Green
            0xff4a3800, // Yellow
            0xffffffff, // Blue
            0xffffffff, // Purple
            0xff4a4234, // White RGB — dark on cream
    };

    /** D-pad gradient light. The D-pad is SOLID on every shell. */
    public static final int[] DPAD_LIGHT = {
            0xfff4f7f9, // Clear — frosted white
            0xff9a8aa8, // Smoky Purple — dusky purple-grey
            0xff9aa2ab, // Smoke Grey
            0xff565c64, // Smoke Black
            0xffa9c9ae, // Green Clear — pale green-grey
            0xffe9eef3, // Off-White
            0xffc22e33, // Red
            0xff3f9e58, // Green
            0xfff5c61d, // Yellow
            0xff3a6ab5, // Blue
            0xff7f4cc0, // Purple
            0xfff0f0f0, // White RGB — light gray
    };

    /** D-pad gradient dark. */
    public static final int[] DPAD_DARK = {
            0xffc3cad1, // Clear
            0xff6a5a7a, // Smoky Purple
            0xff666e77, // Smoke Grey
            0xff2c3036, // Smoke Black
            0xff74967c, // Green Clear
            0xffb9c4cf, // Off-White
            0xff8e1f24, // Red
            0xff256b39, // Green
            0xffd99a06, // Yellow
            0xff21437f, // Blue
            0xff4a2a85, // Purple
            0xffc9ccd1, // White RGB
    };

    /** D-pad arrows + X-groove color. */
    public static final int[] DPAD_MARK = {
            0xff7d868f, 0xff4a3a5c, 0xff3a4249, 0xff17181a, 0xff3c5c44,
            0xff8894a1, 0xff7c1d22, 0xff1e5631, 0xffb8860b, 0xff1c3f6e,
            0xff45267c, 0xff9a9da3,
    };

    /** A button gradient light / dark. */
    public static final int[] A_LIGHT = {
            0xd9f4f7f9, // Clear — frosted light (master art)
            0xc24a4258, 0xc23c434c, 0xc22c3036, 0xc23c5044,
            0xffe9eef3, 0xffc22e33, 0xff3f9e58, 0xfff5c61d, 0xff3a6ab5,
            0xff7f4cc0,
            0xffe05252, // White RGB — A is RED
    };
    public static final int[] A_DARK = {
            0xbccfd6da,
            0xc2282233, 0xc21e2226, 0xc2101113, 0xc21e3324,
            0xffb9c4cf, 0xff8e1f24, 0xff256b39, 0xffd99a06, 0xff21437f,
            0xff4a2a85,
            0xffb02a30, // White RGB — red dark
    };

    /** B button gradient light / dark. */
    public static final int[] B_LIGHT = {
            0xd9f4f7f9,
            0xc24a4258, 0xc23c434c, 0xc22c3036, 0xc23c5044,
            0xffe9eef3, 0xffc22e33, 0xff3f9e58, 0xfff5c61d, 0xff3a6ab5,
            0xff7f4cc0,
            0xff4f83cc, // White RGB — B is BLUE
    };
    public static final int[] B_DARK = {
            0xbccfd6da,
            0xc2282233, 0xc21e2226, 0xc2101113, 0xc21e3324,
            0xffb9c4cf, 0xff8e1f24, 0xff256b39, 0xffd99a06, 0xff21437f,
            0xff4a2a85,
            0xff2b4f9e, // White RGB — blue dark
    };

    /** A/B letter color. */
    public static final int[] AB_TEXT = {
            0xff2c3136, // Clear — dark letters on frosted
            0xffffffff, 0xffffffff, 0xffffffff, 0xffffffff,
            0xff36455c, 0xffffffff, 0xffffffff, 0xff4a3800, 0xffffffff,
            0xffffffff,
            0xff1a1a2e, // White RGB — near-black on red/blue
    };

    private BodyColors() { }

    public static int load(Context c) {
        int i = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY, 0);
        return (i >= 0 && i < NAMES.length) ? i : 0;
    }

    public static void save(Context c, int i) {
        if (i < 0 || i >= NAMES.length)
            return;
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY, i).apply();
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
