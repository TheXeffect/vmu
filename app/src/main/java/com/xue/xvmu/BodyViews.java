package com.xue.xvmu;

import android.content.Context;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;

/**
 * XVMU vc8: the body's own control views, drawn by VmuArt so
 * the app and the widget share one design.
 *
 *  - DpadView: the Retroid D-pad (four raised arms, X groove,
 *    triangle arrows). Touch maps to the VMU gamepad bits
 *    (Up 1, Down 2, Left 4, Right 8); both axes can register at
 *    once, so diagonals work. Release clears the pad's bits.
 *  - LedView: the green activity LED at the top-center tip.
 *    MainActivity flickers it at RANDOM intervals — irregular,
 *    like a real activity light, never a steady pulse.
 *  - BatteryStripView: the three pills on the right rim beside
 *    the screen (GREEN / YELLOW / RED, one lit, steady).
 */
class DpadView extends View {
    interface Listener {
        void onPadMask(int mask);
        void onPadTick();
    }

    private int colorway = 0;
    private int mask = 0;
    private Listener listener;

    DpadView(Context c) {
        super(c);
    }

    void setListener(Listener l) {
        listener = l;
    }

    void setColorway(int i) {
        colorway = i;
        invalidate();
    }

    int mask() {
        return mask;
    }

    void clearMask() {
        if (mask != 0) {
            mask = 0;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float r = Math.min(getWidth(), getHeight()) / 2f * 0.94f;
        VmuArt.drawDpad(canvas, getWidth() / 2f, getHeight() / 2f, r,
                colorway, mask);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float r = Math.min(getWidth(), getHeight()) / 2f;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (listener != null)
                    listener.onPadTick();
                getParent().requestDisallowInterceptTouchEvent(true);
                updateMask(ev.getX() - cx, ev.getY() - cy, r);
                return true;
            case MotionEvent.ACTION_MOVE:
                updateMask(ev.getX() - cx, ev.getY() - cy, r);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                setMask(0);
                return true;
            default:
                return false;
        }
    }

    private void updateMask(float dx, float dy, float r) {
        int m = 0;
        float dead = r * 0.22f;
        if (dy < -dead)
            m |= 1;
        if (dy > dead)
            m |= 2;
        if (dx < -dead)
            m |= 4;
        if (dx > dead)
            m |= 8;
        setMask(m);
    }

    private void setMask(int m) {
        if (m == mask)
            return;
        mask = m;
        invalidate();
        if (listener != null)
            listener.onPadMask(m);
    }
}

/** The top-center activity LED. MainActivity drives the
 * flicker; this view just draws the current state. */
class LedView extends View {
    private boolean on = true;

    LedView(Context c) {
        super(c);
    }

    void setOn(boolean v) {
        if (v == on)
            return;
        on = v;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float r = Math.min(getWidth(), getHeight()) / 2f;
        // Glow spills past the core, so draw centered with the
        // core at ~34% of the view's half-size. (vc9: the view
        // grew to 52x30dp in MainActivity and the core with
        // it — the vc8 ~2.4dp core read as a tiny dot.)
        VmuArt.drawLed(canvas, getWidth() / 2f, getHeight() / 2f, r * 0.34f, on);
    }
}

/** The right-rim battery strip. Set the band (0 green, 1
 * yellow, 2 red) from the device battery level. */
class BatteryStripView extends View {
    private int band = 0;

    BatteryStripView(Context c) {
        super(c);
    }

    void setBand(int b) {
        if (b == band)
            return;
        band = b;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float pillW = getWidth() * 0.62f;
        VmuArt.drawBatteryStrip(canvas, getWidth() / 2f, getHeight() * 0.06f,
                pillW, band);
    }
}
