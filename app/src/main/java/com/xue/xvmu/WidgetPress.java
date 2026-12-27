package com.xue.xvmu;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * XVMU vc17: one discrete widget button press, driven headlessly
 * against the SAME VMU the app plays.
 *
 * State sharing: there is exactly one native session per process
 * and exactly one image file — the path MainActivity keeps in
 * the "xvmu" prefs (files/vmu.bin), which the session autosaves
 * back into. Two cases:
 *
 *  - A session is already live (the app is running, foreground
 *    or backgrounded): the press is applied to that very
 *    session via NativeVmu.setButtons, and the new frame is
 *    read back from it. Nothing is started or stopped.
 *  - No session (app closed / process fresh): a session is
 *    started on the shared image, stepped with the button held
 *    for ~160 ms (about ten core frames at the core's ~60 Hz),
 *    then saved (saveNow) and stopped, leaving the image
 *    exactly where the app will pick it up next launch.
 *
 * Either way the resulting LCD frame is run through the same
 * FxPipeline the app uses and written to the widget frame file
 * (VmuArt.FRAME_FILE) in the same 192x128 PNG form MainActivity
 * saves, so the widget picture after a tap is the real screen.
 *
 * Limits, by the nature of widgets: a press is one discrete tap
 * (press + release) — no holding a direction, no combos, and
 * the picture updates once per tap rather than animating.
 */
final class WidgetPress {

    // Button mask bits, mirroring NativeVmu.setButtons.
    static final int BTN_UP = 1;
    static final int BTN_DOWN = 2;
    static final int BTN_LEFT = 4;
    static final int BTN_RIGHT = 8;
    static final int BTN_A = 16;
    static final int BTN_B = 32;
    static final int BTN_PAUSE = 64;   // the Sleep bit, as in the app

    private static final String PREFS = "xvmu";
    private static final String KEY_IMAGE_PATH = "image_path";

    private WidgetPress() {
    }

    /** Applies one press. Runs on a worker thread; blocks for
     * well under a second in the live-session case and ~2 s
     * worst case when it has to cold-start the core. */
    static void press(Context ctx, int bit) {
        try {
            SharedPreferences prefs =
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            String path = prefs.getString(KEY_IMAGE_PATH, null);
            if (path == null || !new File(path).exists())
                return;   // no VMU loaded — nothing to play yet

            boolean startedHere = false;
            if (!NativeVmu.isActive()) {
                String err = NativeVmu.start(path);
                if (err == null || !err.isEmpty())
                    return;   // core refused (e.g. wedged latch)
                startedHere = true;
                // Wait until the core thread publishes a frame.
                long deadline = System.currentTimeMillis() + 2000;
                while (NativeVmu.frameSeq() <= 0
                        && System.currentTimeMillis() < deadline)
                    Thread.sleep(25);
            }

            tick(ctx);
            NativeVmu.setButtons(bit);
            Thread.sleep(160);
            NativeVmu.setButtons(0);
            // Let the game react and the LCD settle before the
            // snapshot, so the picture shows the press's result.
            Thread.sleep(140);

            int[] px = new int[48 * 32];
            if (NativeVmu.copyPixels(px)) {
                FxSettings.load(ctx);
                int[] processed = new FxPipeline().process(px);
                saveFrame(ctx, processed);
            }
            // Persist the image so the app (and the next cold
            // widget press) continues from this exact state.
            NativeVmu.saveNow();
            if (startedHere)
                NativeVmu.stop();
        } catch (Throwable ignored) {
            // A widget tap must never crash the process; the
            // next update simply re-renders the previous frame.
            try {
                NativeVmu.setButtons(0);
            } catch (Throwable ignored2) {
            }
        }
    }

    /** The same PNG MainActivity.saveWidgetFrame writes. */
    private static void saveFrame(Context ctx, int[] processed) {
        try {
            Bitmap small = Bitmap.createBitmap(processed, 48, 32,
                    Bitmap.Config.ARGB_8888);
            Bitmap big = Bitmap.createScaledBitmap(small, 192, 128, false);
            File f = new File(ctx.getFilesDir(), VmuArt.FRAME_FILE);
            try (OutputStream out = new FileOutputStream(f)) {
                big.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
        } catch (Throwable ignored) {
        }
    }

    /** The app's button-press vibration tick, widget edition. */
    private static void tick(Context ctx) {
        try {
            Vibrator v = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null && v.hasVibrator())
                v.vibrate(VibrationEffect.createOneShot(15,
                        VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Throwable ignored) {
        }
    }
}
