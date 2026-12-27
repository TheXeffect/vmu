package com.xue.xvmu;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.io.File;
import java.util.Random;

/**
 * XVMU vc8: all the drawing for the frozen VMU body design,
 * shared by the app UI and the home-screen widget so the two
 * look IDENTICAL (Xue's rule). Everything is drawn in code —
 * no image assets — so every colorway is the same geometry
 * recolored from the clear master (BodyColors).
 *
 * Pieces:
 *  - the fake internal hardware (PCB, chips, ribbon, battery)
 *    that shows through the translucent shells;
 *  - ShellDrawable: the app body background (hardware + tint +
 *    gloss inside a rounded shell outline, NO screws);
 *  - the Retroid D-pad: four raised arms, X groove at the
 *    center, a small triangle arrow embossed on each arm —
 *    SOLID on every shell, even the translucent ones;
 *  - the green activity LED (top-center tip) and the battery
 *    strip (three pills down the right rim beside the screen,
 *    GREEN / YELLOW / RED top to bottom, exactly one lit);
 *  - renderWidget(): the whole body as one bitmap for the
 *    home-screen widget.
 */
public final class VmuArt {
    private VmuArt() { }

    // Battery strip colors (fixed on every colorway).
    public static final int BATT_GREEN = 0xff39d353;
    public static final int BATT_YELLOW = 0xffffd60a;
    public static final int BATT_RED = 0xffff453a;
    public static final int LED_GREEN = 0xff4dff5e;

    /** Which strip light is on for a device battery percentage:
     * 0 = green (60–100), 1 = yellow (~40–59), 2 = red (<40). */
    public static int batteryBand(int pct) {
        if (pct >= 60)
            return 0;
        if (pct >= 40)
            return 1;
        return 2;
    }

    // ------------------------------------------------------------------
    // Fake internal hardware (seen through translucent shells)
    // ------------------------------------------------------------------
    private static Bitmap hardwareCache;
    private static int hardwareCacheW, hardwareCacheH;

    /** The internals bitmap, drawn once per size with a fixed
     * seed so it looks the same on every draw: green PCB with
     * traces and gold pads, black chips, a copper ribbon cable,
     * a battery pack, caps and wires. No screws (Xue's rule). */
    public static Bitmap hardwareBitmap(int w, int h) {
        if (w <= 0 || h <= 0)
            return null;
        if (hardwareCache != null && hardwareCacheW == w && hardwareCacheH == h)
            return hardwareCache;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        drawHardware(c, new RectF(0, 0, w, h));
        hardwareCache = b;
        hardwareCacheW = w;
        hardwareCacheH = h;
        return b;
    }

    public static void drawHardware(Canvas c, RectF area) {
        float w = area.width(), h = area.height();
        float x0 = area.left, y0 = area.top;
        Random rnd = new Random(20261227L);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        // PCB base: deep green with a soft vertical falloff.
        p.setShader(new LinearGradient(x0, y0, x0, y0 + h,
                0xff0e6e39, 0xff074726, Shader.TileMode.CLAMP));
        c.drawRect(area, p);
        p.setShader(null);

        // Traces: thin lighter-green orthogonal runs + gold runs.
        p.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 90; i++) {
            p.setColor(rnd.nextBoolean() ? 0x550f8a48 : 0x44d4af37);
            p.setStrokeWidth(Math.max(1f, w * 0.0022f));
            float sx = x0 + rnd.nextFloat() * w;
            float sy = y0 + rnd.nextFloat() * h;
            Path t = new Path();
            t.moveTo(sx, sy);
            float cxp = sx, cyp = sy;
            for (int s = 0; s < 3; s++) {
                if (rnd.nextBoolean())
                    cxp += (rnd.nextFloat() - 0.5f) * w * 0.36f;
                else
                    cyp += (rnd.nextFloat() - 0.5f) * h * 0.30f;
                t.lineTo(cxp, cyp);
            }
            c.drawPath(t, p);
        }
        p.setStyle(Paint.Style.FILL);

        // Gold pad clusters.
        p.setColor(0xffc9a227);
        for (int i = 0; i < 26; i++) {
            float px = x0 + rnd.nextFloat() * w;
            float py = y0 + rnd.nextFloat() * h;
            float s = w * 0.012f;
            c.drawRect(px, py, px + s, py + s * 0.6f, p);
        }

        // Copper ribbon cable: a vertical band left of center
        // with fine vertical stripes (the screen's flex cable).
        RectF ribbon = new RectF(x0 + w * 0.30f, y0, x0 + w * 0.44f, y0 + h * 0.52f);
        p.setColor(0xffb45f1f);
        c.drawRect(ribbon, p);
        p.setColor(0x66803c10);
        for (float x = ribbon.left + w * 0.008f; x < ribbon.right; x += w * 0.011f)
            c.drawRect(x, ribbon.top, x + w * 0.004f, ribbon.bottom, p);

        // Chips: near-black rounded rects with pin stubs.
        drawChip(c, p, x0 + w * 0.70f, y0 + h * 0.40f, w * 0.17f, h * 0.085f);
        drawChip(c, p, x0 + w * 0.06f, y0 + h * 0.44f, w * 0.11f, h * 0.05f);
        drawChip(c, p, x0 + w * 0.47f, y0 + h * 0.575f, w * 0.13f, h * 0.07f);
        drawChip(c, p, x0 + w * 0.44f, y0 + h * 0.685f, w * 0.08f, h * 0.055f);
        drawChip(c, p, x0 + w * 0.09f, y0 + h * 0.815f, w * 0.10f, h * 0.05f);

        // Small parts: tan/blue resistor blocks in loose rows.
        for (int i = 0; i < 40; i++) {
            p.setColor(rnd.nextBoolean() ? 0xffc8a165 : 0xff2a4d8f);
            float px = x0 + rnd.nextFloat() * w;
            float py = y0 + rnd.nextFloat() * h;
            c.drawRect(px, py, px + w * 0.02f, py + h * 0.008f, p);
        }

        // Silver caps.
        for (int i = 0; i < 5; i++) {
            float px = x0 + (0.12f + rnd.nextFloat() * 0.76f) * w;
            float py = y0 + (0.15f + rnd.nextFloat() * 0.7f) * h;
            float r = w * 0.026f;
            p.setColor(0xffc7ccd1);
            c.drawCircle(px, py, r, p);
            p.setColor(0xff7d838a);
            c.drawCircle(px, py, r * 0.62f, p);
        }

        // Battery pack: the big dark block, lower right (it is
        // part of the internals on the clear master; solids hide
        // it under their opaque shell, so no separate panel is
        // ever drawn on a solid).
        RectF pack = new RectF(x0 + w * 0.38f, y0 + h * 0.775f,
                x0 + w * 0.90f, y0 + h * 0.955f);
        p.setColor(0xff1b1d20);
        c.drawRoundRect(pack, w * 0.015f, w * 0.015f, p);
        p.setColor(0xff2c2f34);
        c.drawRect(pack.left, pack.top, pack.right, pack.top + h * 0.012f, p);

        // A few colored wires sweeping the lower left.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, w * 0.006f));
        int[] wireColors = {0xffd3542e, 0xffe0a32e, 0xff3e6fd9, 0xffd9d9d9};
        for (int i = 0; i < wireColors.length; i++) {
            p.setColor(wireColors[i]);
            Path wire = new Path();
            wire.moveTo(x0 + w * 0.34f, y0 + h * (0.80f + i * 0.012f));
            wire.cubicTo(x0 + w * 0.16f, y0 + h * 0.86f,
                    x0 + w * 0.30f, y0 + h * 0.93f,
                    x0 + w * 0.20f, y0 + h * 0.985f);
            c.drawPath(wire, p);
        }
        p.setStyle(Paint.Style.FILL);
    }

    private static void drawChip(Canvas c, Paint p, float x, float y, float w, float h) {
        p.setColor(0xff101216);
        RectF chip = new RectF(x, y, x + w, y + h);
        c.drawRoundRect(chip, w * 0.06f, w * 0.06f, p);
        p.setColor(0xff9aa0a6);
        float pin = w * 0.045f;
        for (float px = x + pin; px < x + w - pin; px += pin * 1.9f) {
            c.drawRect(px, y - pin * 0.7f, px + pin * 0.8f, y, p);
            c.drawRect(px, y + h, px + pin * 0.8f, y + h + pin * 0.7f, p);
        }
        p.setColor(0xff23262b);
        c.drawCircle(x + w * 0.22f, y + h * 0.3f, w * 0.045f, p);
    }

    // ------------------------------------------------------------------
    // Shell background for the app body
    // ------------------------------------------------------------------
    /** Body background: rounded shell; translucent colorways get
     * the hardware bitmap under their tint, solids get their
     * glossy gradient alone. Gloss streak + edge on top. */
    public static class ShellDrawable extends Drawable {
        private final int colorway;
        private final float radiusPx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        public ShellDrawable(int colorway, float radiusPx) {
            this.colorway = colorway;
            this.radiusPx = radiusPx;
        }

        @Override
        public void draw(Canvas canvas) {
            android.graphics.Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0)
                return;
            RectF r = new RectF(b);
            Path clip = new Path();
            clip.addRoundRect(r, radiusPx, radiusPx, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            if (BodyColors.TRANSLUCENT[colorway]) {
                Bitmap hw = hardwareBitmap(b.width(), b.height());
                if (hw != null)
                    canvas.drawBitmap(hw, b.left, b.top, paint);
            }
            paint.setShader(new LinearGradient(b.left, b.top, b.right, b.bottom,
                    new int[]{BodyColors.LIGHT[colorway], BodyColors.MID[colorway],
                            BodyColors.DARK[colorway]},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawRect(r, paint);
            paint.setShader(null);
            // Gloss: a soft white sheen across the top.
            paint.setShader(new LinearGradient(b.left, b.top, b.left, b.top + b.height() * 0.35f,
                    0x2effffff, 0x00ffffff, Shader.TileMode.CLAMP));
            canvas.drawRect(r, paint);
            paint.setShader(null);
            canvas.restore();
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, b.width() * 0.0025f));
            paint.setColor(BodyColors.EDGE[colorway]);
            canvas.drawRoundRect(r, radiusPx, radiusPx, paint);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    // ------------------------------------------------------------------
    // Retroid D-pad
    // ------------------------------------------------------------------
    /**
     * Draws the Retroid D-pad centered at (cx, cy) with outer
     * radius r: a shallow dish, four raised arms, the X groove
     * cut across the center, and a triangle arrow embossed on
     * each arm. pressedMask uses the VMU bits (Up 1, Down 2,
     * Left 4, Right 8); a pressed arm shades darker.
     */
    public static void drawDpad(Canvas c, float cx, float cy, float r,
                                int colorway, int pressedMask) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        int light = BodyColors.DPAD_LIGHT[colorway];
        int dark = BodyColors.DPAD_DARK[colorway];
        int mark = BodyColors.DPAD_MARK[colorway];

        // Dish the pad sits in.
        p.setShader(new RadialGradient(cx, cy, r * 1.06f,
                new int[]{0x1a000000, 0x00000000},
                new float[]{0.82f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r * 1.06f, p);
        p.setShader(null);

        // The plus: two rounded bars with one gradient.
        float arm = r * 0.335f; // half-width of an arm
        float rad = r * 0.10f;
        p.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                light, dark, Shader.TileMode.CLAMP));
        RectF vbar = new RectF(cx - arm, cy - r, cx + arm, cy + r);
        RectF hbar = new RectF(cx - r, cy - arm, cx + r, cy + arm);
        c.drawRoundRect(vbar, rad, rad, p);
        c.drawRoundRect(hbar, rad, rad, p);
        p.setShader(null);

        // Pressed arm shading.
        p.setColor(0x38000000);
        if ((pressedMask & 1) != 0)
            c.drawRoundRect(new RectF(cx - arm, cy - r, cx + arm, cy - arm * 0.4f), rad, rad, p);
        if ((pressedMask & 2) != 0)
            c.drawRoundRect(new RectF(cx - arm, cy + arm * 0.4f, cx + arm, cy + r), rad, rad, p);
        if ((pressedMask & 4) != 0)
            c.drawRoundRect(new RectF(cx - r, cy - arm, cx - arm * 0.4f, cy + arm), rad, rad, p);
        if ((pressedMask & 8) != 0)
            c.drawRoundRect(new RectF(cx + arm * 0.4f, cy - arm, cx + r, cy + arm), rad, rad, p);

        // X groove across the center.
        p.setColor(mark);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.055f);
        p.setStrokeCap(Paint.Cap.ROUND);
        float g = arm * 0.92f;
        c.drawLine(cx - g, cy - g, cx + g, cy + g, p);
        c.drawLine(cx - g, cy + g, cx + g, cy - g, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);

        // Triangle arrows, one per arm, pointing outward.
        drawTriangle(c, p, cx, cy - r * 0.66f, r * 0.13f, 0);      // up
        drawTriangle(c, p, cx, cy + r * 0.66f, r * 0.13f, 180);    // down
        drawTriangle(c, p, cx - r * 0.66f, cy, r * 0.13f, 270);    // left
        drawTriangle(c, p, cx + r * 0.66f, cy, r * 0.13f, 90);     // right
    }

    private static void drawTriangle(Canvas c, Paint p, float cx, float cy,
                                     float size, int deg) {
        double a = Math.toRadians(deg);
        // Tip points "up" at deg 0; rotate around center.
        float[][] pts = {{0, -1}, {-0.8f, 0.65f}, {0.8f, 0.65f}};
        Path t = new Path();
        for (int i = 0; i < pts.length; i++) {
            float x = pts[i][0] * size, y = pts[i][1] * size;
            float rx = (float) (x * Math.cos(a) - y * Math.sin(a));
            float ry = (float) (x * Math.sin(a) + y * Math.cos(a));
            if (i == 0)
                t.moveTo(cx + rx, cy + ry);
            else
                t.lineTo(cx + rx, cy + ry);
        }
        t.close();
        c.drawPath(t, p);
    }

    // ------------------------------------------------------------------
    // Activity LED + battery strip
    // ------------------------------------------------------------------
    /** The green activity LED at the body's top-center tip. */
    public static void drawLed(Canvas c, float cx, float cy, float r, boolean on) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (on) {
            p.setShader(new RadialGradient(cx, cy, r * 3.2f,
                    new int[]{0x9939d353, 0x00000000},
                    new float[]{0.25f, 1f}, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r * 3.2f, p);
            p.setShader(null);
            p.setColor(LED_GREEN);
            c.drawCircle(cx, cy, r, p);
            p.setColor(0xd8ffffff);
            c.drawCircle(cx, cy, r * 0.38f, p);
        } else {
            p.setColor(0xff175c26);
            c.drawCircle(cx, cy, r, p);
        }
    }

    /**
     * The battery strip: three pills in a tight vertical stack,
     * fixed order GREEN / YELLOW / RED top to bottom. Exactly one
     * is lit (steady); the other two stay clear with a faint
     * outline. (cx, top) is the center-x and top of the stack;
     * pillW is the pill width.
     */
    public static void drawBatteryStrip(Canvas c, float cx, float top,
                                        float pillW, int band) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float pillH = pillW * 0.46f;
        float gap = pillH * 0.45f;
        int[] colors = {BATT_GREEN, BATT_YELLOW, BATT_RED};
        for (int i = 0; i < 3; i++) {
            float y = top + i * (pillH + gap);
            RectF pill = new RectF(cx - pillW / 2, y, cx + pillW / 2, y + pillH);
            if (i == band) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(colors[i]);
                p.setShadowLayer(pillH * 0.5f, 0, 0, colors[i]);
                c.drawRoundRect(pill, pillH / 2, pillH / 2, p);
                p.clearShadowLayer();
            } else {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(1f, pillH * 0.10f));
                p.setColor(0x8affffff);
                c.drawRoundRect(pill, pillH / 2, pillH / 2, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
    }

    // ------------------------------------------------------------------
    // Widget composite
    // ------------------------------------------------------------------
    public static final String FRAME_FILE = "widget_frame.png";
    public static final String PREF_GAME = "game_name";

    /**
     * Renders the whole VMU body as one bitmap for the widget:
     * same layout proportions as the app — screen (last saved
     * frame, or a placeholder) at top, Load/Save/Link/Screen row,
     * Pause pill, black info block, D-pad bottom-left, A/B
     * bottom-right, LED on at the tip, battery strip on the
     * right rim beside the screen. Tapping anywhere on the
     * widget opens the app (the provider sets the intent).
     */
    public static Bitmap renderWidget(Context ctx, int w, int h, int batteryPct) {
        if (w <= 0 || h <= 0)
            return null;
        int colorway = BodyColors.load(ctx);
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float W = w, H = h;
        float radius = W * 0.075f;

        // Body shell.
        RectF body = new RectF(0, 0, W, H);
        Path clip = new Path();
        clip.addRoundRect(body, radius, radius, Path.Direction.CW);
        c.save();
        c.clipPath(clip);
        if (BodyColors.TRANSLUCENT[colorway]) {
            Bitmap hw = hardwareBitmap(w, h);
            if (hw != null)
                c.drawBitmap(hw, 0, 0, p);
        }
        p.setShader(new LinearGradient(0, 0, W, H,
                new int[]{BodyColors.LIGHT[colorway], BodyColors.MID[colorway],
                        BodyColors.DARK[colorway]},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(body, p);
        p.setShader(null);
        p.setShader(new LinearGradient(0, 0, 0, H * 0.35f,
                0x2effffff, 0x00ffffff, Shader.TileMode.CLAMP));
        c.drawRect(body, p);
        p.setShader(null);
        c.restore();
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, W * 0.004f));
        p.setColor(BodyColors.EDGE[colorway]);
        c.drawRoundRect(body, radius, radius, p);
        p.setStyle(Paint.Style.FILL);

        float mx = W * 0.055f;

        // Activity LED at the top-center tip.
        drawLed(c, W * 0.5f, H * 0.020f, W * 0.011f, true);

        // Screen bezel + LCD (the screen CONTENT is the app's own
        // frame, saved by MainActivity; placeholder until then).
        RectF bezel = new RectF(mx, H * 0.038f, W - mx, H * 0.378f);
        p.setShader(new LinearGradient(bezel.left, bezel.top, bezel.right, bezel.bottom,
                0xff253447, 0xff16202c, Shader.TileMode.CLAMP));
        c.drawRoundRect(bezel, W * 0.03f, W * 0.03f, p);
        p.setShader(null);
        RectF screen = new RectF(bezel.left + W * 0.026f, bezel.top + W * 0.026f,
                bezel.right - W * 0.026f, bezel.bottom - W * 0.026f);
        Bitmap frame = null;
        try {
            File f = new File(ctx.getFilesDir(), FRAME_FILE);
            if (f.exists())
                frame = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
        } catch (Throwable ignored) {
        }
        if (frame != null) {
            c.save();
            Path sp = new Path();
            sp.addRoundRect(screen, W * 0.018f, W * 0.018f, Path.Direction.CW);
            c.clipPath(sp);
            c.drawBitmap(frame, null, screen, p);
            c.restore();
        } else {
            p.setColor(0xff9aa78d);
            c.drawRoundRect(screen, W * 0.018f, W * 0.018f, p);
            p.setColor(0xff2b3326);
            p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(W * 0.075f);
            c.drawText("XVMU", screen.centerX(),
                    screen.centerY() + W * 0.026f, p);
            p.setTextAlign(Paint.Align.LEFT);
        }

        // Battery strip on the right rim beside the screen.
        drawBatteryStrip(c, W * 0.972f, H * 0.055f, W * 0.034f,
                batteryBand(batteryPct));

        // Top row: Load / Save / Link / Screen.
        String[] labels = {"Load", "Save", "Link", "Screen"};
        float rowTop = H * 0.398f, rowH = H * 0.058f;
        float gap = W * 0.018f;
        float btnW = (W - 2 * mx - 3 * gap) / 4f;
        p.setTypeface(android.graphics.Typeface.DEFAULT);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(rowH * 0.40f);
        for (int i = 0; i < 4; i++) {
            float x = mx + i * (btnW + gap);
            RectF btn = new RectF(x, rowTop, x + btnW, rowTop + rowH);
            p.setShader(new LinearGradient(x, rowTop, x, rowTop + rowH,
                    BodyColors.topLight(colorway, i), BodyColors.topDark(colorway, i),
                    Shader.TileMode.CLAMP));
            c.drawRoundRect(btn, rowH * 0.30f, rowH * 0.30f, p);
            p.setShader(null);
            p.setColor(BodyColors.BTN_TEXT[colorway]);
            c.drawText(labels[i], btn.centerX(),
                    btn.centerY() + rowH * 0.14f, p);
        }

        // Pause pill.
        RectF pause = new RectF(W * 0.29f, H * 0.472f, W * 0.71f, H * 0.524f);
        p.setColor(BodyColors.PAUSE_BG[colorway]);
        c.drawRoundRect(pause, H * 0.026f, H * 0.026f, p);
        p.setColor(BodyColors.PAUSE_TEXT[colorway]);
        p.setTextSize(H * 0.021f);
        c.drawText("PAUSE", pause.centerX(), pause.centerY() + H * 0.0075f, p);

        // Black info block.
        RectF info = new RectF(mx, H * 0.545f, W - mx, H * 0.628f);
        p.setColor(0xff0a0c0e);
        c.drawRoundRect(info, W * 0.03f, W * 0.03f, p);
        String game = ctx.getSharedPreferences(BodyColors.PREFS, Context.MODE_PRIVATE)
                .getString(PREF_GAME, "");
        p.setColor(0xffffffff);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextSize(H * 0.0235f);
        c.drawText(game == null || game.isEmpty() ? "XVMU" : "XVMU — " + game,
                info.centerX(), info.top + H * 0.036f, p);
        p.setTypeface(android.graphics.Typeface.DEFAULT);
        p.setColor(0xff7fb2e5);
        p.setTextSize(H * 0.0205f);
        c.drawText(game == null || game.isEmpty()
                        ? "No VMU loaded" : "Playing: " + game,
                info.centerX(), info.top + H * 0.066f, p);
        p.setTextAlign(Paint.Align.LEFT);

        // D-pad bottom-left, A/B bottom-right (B above A, as on
        // the real VMU and in the app).
        drawDpad(c, W * 0.255f, H * 0.775f, W * 0.185f, colorway, 0);
        drawAbButton(c, W * 0.845f, H * 0.720f, W * 0.098f, "B",
                BodyColors.B_LIGHT[colorway], BodyColors.B_DARK[colorway],
                BodyColors.AB_TEXT[colorway]);
        drawAbButton(c, W * 0.630f, H * 0.790f, W * 0.098f, "A",
                BodyColors.A_LIGHT[colorway], BodyColors.A_DARK[colorway],
                BodyColors.AB_TEXT[colorway]);
        return out;
    }

    private static void drawAbButton(Canvas c, float cx, float cy, float r,
                                     String letter, int light, int dark, int textColor) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.5f,
                light, dark, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, r, p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, r * 0.045f));
        p.setColor(0x55000000);
        c.drawCircle(cx, cy, r * 0.97f, p);
        p.setStyle(Paint.Style.FILL);
        p.setColor(textColor);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(r * 0.95f);
        c.drawText(letter, cx, cy + r * 0.34f, p);
        p.setTextAlign(Paint.Align.LEFT);
    }
}
