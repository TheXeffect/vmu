package com.xue.xvmu;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.os.BatteryManager;
import android.os.Bundle;
import android.widget.RemoteViews;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * XVMU vc8: the home-screen widget — the same VMU body as the
 * app (rendered by VmuArt from the same BodyColors pick, with
 * the last VMU frame the app saved, the battery strip lit for
 * the phone's real battery level, and the activity LED on).
 * Tapping the widget opens XVMU. The app asks for a re-render
 * whenever the body color changes or a new frame is saved.
 *
 * vc17: the widget is playable — the layout's transparent
 * overlay regions over the D-pad, A, B and Pause are wired to
 * per-button broadcast PendingIntents; onReceive hands the
 * press to WidgetPress on a single-thread executor (so taps
 * serialize, one discrete press at a time) and re-renders.
 */
public class XvmuWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_BUTTON = "com.xue.xvmu.WIDGET_BTN";
    public static final String EXTRA_BUTTON = "btn";

    private static final ExecutorService PRESS_EXEC =
            Executors.newSingleThreadExecutor();

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent != null && ACTION_BUTTON.equals(intent.getAction())) {
            final int bit = intent.getIntExtra(EXTRA_BUTTON, 0);
            if (bit == 0)
                return;
            final Context appCtx = ctx.getApplicationContext();
            final PendingResult result = goAsync();
            PRESS_EXEC.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        WidgetPress.press(appCtx, bit);
                        updateAll(appCtx);
                    } finally {
                        result.finish();
                    }
                }
            });
            return;
        }
        super.onReceive(ctx, intent);
    }

    @Override
    public void onUpdate(Context ctx, AppWidgetManager mgr, int[] ids) {
        for (int id : ids)
            updateOne(ctx, mgr, id, null);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context ctx, AppWidgetManager mgr,
                                          int id, Bundle newOptions) {
        updateOne(ctx, mgr, id, newOptions);
    }

    /** Re-render every placed widget. */
    static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(
                    new ComponentName(ctx, XvmuWidgetProvider.class));
            if (ids != null)
                for (int id : ids)
                    updateOne(ctx, mgr, id, null);
        } catch (Throwable ignored) {
        }
    }

    private static void updateOne(Context ctx, AppWidgetManager mgr, int id, Bundle options) {
        if (options == null)
            options = mgr.getAppWidgetOptions(id);
        float density = ctx.getResources().getDisplayMetrics().density;
        int wDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180);
        int hDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 300);
        int w = Math.max(120, Math.round(wDp * density));
        int h = Math.max(200, Math.round(hDp * density));
        // Keep the parcel small: cap the long edge.
        int maxPx = 1100;
        if (Math.max(w, h) > maxPx) {
            float s = (float) maxPx / Math.max(w, h);
            w = Math.round(w * s);
            h = Math.round(h * s);
        }
        // Keep the body's own proportions (the design is a tall
        // VMU, roughly 9:15) so the render never stretches.
        float target = 9f / 15f;
        if ((float) w / h > target)
            w = Math.round(h * target);
        else
            h = Math.round(w / target);

        Bitmap bmp = VmuArt.renderWidget(ctx, w, h, batteryPct(ctx));
        RemoteViews views = new RemoteViews(ctx.getPackageName(), R.layout.xvmu_widget);
        if (bmp != null)
            views.setImageViewBitmap(R.id.widget_body, bmp);
        Intent open = new Intent(ctx, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(ctx, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_body, pi);
        setButtonIntent(ctx, views, R.id.widget_btn_up, WidgetPress.BTN_UP);
        setButtonIntent(ctx, views, R.id.widget_btn_down, WidgetPress.BTN_DOWN);
        setButtonIntent(ctx, views, R.id.widget_btn_left, WidgetPress.BTN_LEFT);
        setButtonIntent(ctx, views, R.id.widget_btn_right, WidgetPress.BTN_RIGHT);
        setButtonIntent(ctx, views, R.id.widget_btn_a, WidgetPress.BTN_A);
        setButtonIntent(ctx, views, R.id.widget_btn_b, WidgetPress.BTN_B);
        setButtonIntent(ctx, views, R.id.widget_btn_pause, WidgetPress.BTN_PAUSE);
        mgr.updateAppWidget(id, views);
    }

    /** Wire one overlay region to a broadcast back to this
     * provider carrying the button's mask bit. The request
     * code is the bit itself, so each button's PendingIntent
     * stays distinct under FLAG_UPDATE_CURRENT. */
    private static void setButtonIntent(Context ctx, RemoteViews views, int viewId, int bit) {
        Intent i = new Intent(ctx, XvmuWidgetProvider.class);
        i.setAction(ACTION_BUTTON);
        i.putExtra(EXTRA_BUTTON, bit);
        PendingIntent pi = PendingIntent.getBroadcast(ctx, bit, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(viewId, pi);
    }

    static int batteryPct(Context ctx) {
        try {
            Intent batt = ctx.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (batt != null) {
                int level = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = batt.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                if (level >= 0 && scale > 0)
                    return level * 100 / scale;
            }
        } catch (Throwable ignored) {
        }
        return 100;
    }

    /** Ask every placed widget to re-render (color changed, new
     * frame saved). Safe to call when no widget is placed. */
    public static void requestUpdate(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(
                    new ComponentName(ctx, XvmuWidgetProvider.class));
            if (ids != null && ids.length > 0) {
                Intent i = new Intent(ctx, XvmuWidgetProvider.class);
                i.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
                i.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids);
                ctx.sendBroadcast(i);
            }
        } catch (Throwable ignored) {
        }
    }
}
