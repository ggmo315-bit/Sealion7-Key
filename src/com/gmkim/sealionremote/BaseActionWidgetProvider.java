package com.gmkim.sealionremote;

import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Shared one-tap home screen widget: a large icon only, tap runs one remote command. */
abstract class BaseActionWidgetProvider extends AppWidgetProvider {
    static final String ACTION_CLICK = "com.gmkim.sealionremote.WIDGET_CLICK";

    /** Set on taps that come from the status notification (which also shows on the lock screen). */
    static final String EXTRA_FROM_NOTIF = "from_notif";

    abstract String actionId();

    /** Click intent for a button in the status notification. */
    static PendingIntent notifClick(Context c, Class<? extends BaseActionWidgetProvider> cls) {
        Intent click = new Intent(c, cls);
        click.setAction(ACTION_CLICK);
        click.putExtra(EXTRA_FROM_NOTIF, true);
        return PendingIntent.getBroadcast(c, cls.getName().hashCode() + 1, click,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    abstract int iconRes();

    abstract int iconColor();

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) updateOne(context, manager, id);
    }

    private String labelFor() {
        switch (actionId()) {
            case "depart": return "출차 준비";
            case "unlock": return "잠금 해제";
            case "lock": return "잠금";
            case "air_on": return "공조 켜기";
            case "air_off": return "공조 끄기";
            default: return "";
        }
    }

    private void updateOne(Context context, AppWidgetManager manager, int id) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_button);
        views.setImageViewResource(R.id.widget_icon, iconRes());
        views.setInt(R.id.widget_icon, "setColorFilter", iconColor());
        views.setTextViewText(R.id.widget_label, labelFor());
        Intent click = new Intent(context, getClass());
        click.setAction(ACTION_CLICK);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (android.os.Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pi = PendingIntent.getBroadcast(context, getClass().getName().hashCode(), click, flags);
        views.setOnClickPendingIntent(R.id.widget_icon, pi);
        manager.updateAppWidget(id, views);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (context == null || intent == null) return;
        if (!ACTION_CLICK.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        final String action = actionId();
        if (intent.getBooleanExtra(EXTRA_FROM_NOTIF, false)
                && ("unlock".equals(action) || "depart".equals(action))) {
            // Anyone holding the locked phone can tap a notification button:
            // never open the car from the lock screen.
            KeyguardManager km = (KeyguardManager) app.getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                DiagLog.log(app, "btn", action + " refused: phone locked");
                ProximityService.announceCommand(app,
                        labelFor() + ": 폰 잠금을 풀고 눌러 주세요", R.raw.snd_fail);
                return;
            }
        }
        // A broadcast may only run for a few seconds: longer and Android kills the whole
        // app, background service included. Let the foreground service do the work.
        try {
            Notifier.setPending(action, 90000L);
            ProximityService.refreshNotification();
            Intent run = new Intent(app, ProximityService.class);
            run.setAction(ProximityService.ACTION_RUN);
            run.putExtra(ProximityService.EXTRA_RUN_ID, action);
            app.startForegroundService(run);
            return;
        } catch (Exception e) {
            DiagLog.log(app, "btn", action + " service start failed: " + e);
        }
        final PendingResult pending = goAsync();
        // Show at once that the tap was taken: half-way colour until the result is known.
        Notifier.setPending(action, 90000L);
        ProximityService.refreshNotification();
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = WidgetExecutor.run(app, action);
            } finally {
                // After a success keep the half-way colour until the car's new state is read.
                if (ok && !"depart".equals(action)) Notifier.setPending(action, 12000L);
                else Notifier.clearPending(action);
                ProximityService.refreshNotification();
                pending.finish();
            }
        }).start();
    }
}
