package com.gmkim.sealionremote;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Alarm-triggered start of the background service after an app update. */
public class RestartReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        try {
            DiagLog.log(context, "sys", "restart alarm");
            if (!Prefs.hasAccount(context)) return;
            if (!Prefs.proxEnabled(context) && !Prefs.notifBg(context)) return;
            Intent i = new Intent(context, ProximityService.class);
            i.setAction(ProximityService.ACTION_START);
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Exception e) {
            try {
                Notifier.updateStatus(context, "○ 백그라운드가 꺼졌어요 — 앱을 열어 다시 켜 주세요");
            } catch (Exception ignored) {
            }
        }
    }
}
