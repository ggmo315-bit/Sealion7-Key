package com.gmkim.sealionremote;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

/** Restarts the background service after reboot or an app update. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String a = intent.getAction();
        boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(a);
        boolean replaced = Intent.ACTION_MY_PACKAGE_REPLACED.equals(a);
        if (!boot && !replaced) return;
        DiagLog.log(context, "sys", "boot receiver: " + a);
        if (!Prefs.hasAccount(context)) return;
        if (!Prefs.proxEnabled(context) && !Prefs.notifBg(context)) return;
        try {
            Intent i = new Intent(context, ProximityService.class);
            i.setAction(ProximityService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Exception ignored) {
            // Android 12+ may block a background foreground-service start from
            // MY_PACKAGE_REPLACED; schedule an alarm so the service starts again.
        }
        if (replaced) {
            scheduleRestart(context, 2500L);
            try {
                Notifier.updateStatus(context, "○ 백그라운드 상태 알림 꺼짐 — 눌러서 다시 켜기");
            } catch (Exception ignored) {
            }
        }
    }

    private void scheduleRestart(Context context, long delayMs) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(context, ProximityService.class);
            i.setAction(ProximityService.ACTION_START);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi;
            if (Build.VERSION.SDK_INT >= 26) {
                pi = PendingIntent.getForegroundService(context, 7002, i, flags);
            } else {
                pi = PendingIntent.getService(context, 7002, i, flags);
            }
            long at = SystemClock.elapsedRealtime() + delayMs;
            try {
                if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
                else am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
            } catch (Exception e) {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi);
            }
        } catch (Exception ignored) {
        }
    }
}
