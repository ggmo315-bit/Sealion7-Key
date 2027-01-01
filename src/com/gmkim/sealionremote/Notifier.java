package com.gmkim.sealionremote;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.ToneGenerator;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.widget.RemoteViews;

/** Notification channels and builders (status foreground notification + alerts). */
final class Notifier {

    static final String CH_STATUS = "status";
    static final String CH_ALERTS = "alerts";
    static final String CH_ALERTS_SOUND = "alerts_sound";
    static final String CH_ALERTS_STARTER = "alerts_starter";
    static final String CH_ALERTS_SILENT = "alerts_silent";

    static final int ID_STATUS = 1;
    static final int ID_ALERT = 2;
    static final int ID_CMD = 3;
    static final int ID_ALERT_DOOR = 4;
    static final int ID_ALERT_BATTERY = 5;
    static final int ID_ALERT_PROX = 6;

    private Notifier() {
    }

    static void ensureChannels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CH_STATUS) == null) {
            NotificationChannel st = new NotificationChannel(CH_STATUS, "백그라운드 상태", NotificationManager.IMPORTANCE_LOW);
            st.setShowBadge(false);
            st.setSound(null, null);
            nm.createNotificationChannel(st);
        }
        if (nm.getNotificationChannel(CH_ALERTS_SOUND) == null) {
            NotificationChannel na = new NotificationChannel(CH_ALERTS_SOUND, "경고·잠금 알림 (소리)", NotificationManager.IMPORTANCE_HIGH);
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            AudioAttributes aa = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            na.setSound(uri, aa);
            na.enableVibration(true);
            nm.createNotificationChannel(na);
        }
        if (nm.getNotificationChannel(CH_ALERTS_STARTER) == null) {
            NotificationChannel na = new NotificationChannel(CH_ALERTS_STARTER, "경고·잠금 알림 (원격시동기 소리)", NotificationManager.IMPORTANCE_HIGH);
            Uri uri = Uri.parse("android.resource://" + c.getPackageName() + "/" + R.raw.remote_start);
            AudioAttributes aa = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            na.setSound(uri, aa);
            na.enableVibration(true);
            nm.createNotificationChannel(na);
        }
        if (nm.getNotificationChannel(CH_ALERTS_SILENT) == null) {
            NotificationChannel ns = new NotificationChannel(CH_ALERTS_SILENT, "경고·잠금 알림 (무음)", NotificationManager.IMPORTANCE_HIGH);
            ns.setSound(null, null);
            ns.enableVibration(false);
            nm.createNotificationChannel(ns);
        }
    }

    private static String alertChannel(Context c) {
        return Prefs.notifSound(c) ? CH_ALERTS_STARTER : CH_ALERTS_SILENT;
    }

    /** Play the old remote-starter chirp for an alert, respecting silent mode and the sound toggle. */
    static void playAlertSound(Context c) {
        playSound(c, R.raw.remote_start);
    }

    /** Play a short function-specific sound (respects the sound toggle and silent mode). */
    static void playSound(Context c, int resId) {
        if (!Prefs.notifSound(c)) return;
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
            // Use AudioAttributes at creation time: calling setAudioStreamType() after
            // MediaPlayer.create() (already prepared) throws IllegalStateException and
            // silently kills the sound.
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            final MediaPlayer mp = MediaPlayer.create(c, resId, attrs, 0);
            if (mp == null) {
                fallbackTone();
                return;
            }
            float v = Prefs.soundVolume(c) / 100f;
            mp.setVolume(v, v);
            mp.setOnCompletionListener(m -> {
                try {
                    m.release();
                } catch (Exception ignored) {
                }
            });
            mp.start();
        } catch (Exception e) {
            fallbackTone();
        }
    }

    static boolean isSoundAllowed(Context c) {
        if (!Prefs.notifSound(c)) return false;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        return am == null || am.getRingerMode() == AudioManager.RINGER_MODE_NORMAL;
    }

    private static void fallbackTone() {
        try {
            ToneGenerator tg = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70);
            tg.startTone(ToneGenerator.TONE_PROP_BEEP, 80);
        } catch (Exception ignored) {
        }
    }

    /** Command result notification (silent channel; the function sound is played separately). */
    static void alertWithSound(Context c, int id, String title, String text, int soundRes) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        ensureChannels(c);
        if (canAlert(c)) {
            try {
                Notification n = new Notification.Builder(c, CH_ALERTS_SILENT)
                        .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                        .setContentTitle(title)
                        .setContentText(text)
                        .setStyle(new Notification.BigTextStyle().bigText(text))
                        .setContentIntent(openApp(c))
                        .setAutoCancel(true)
                        .build();
                nm.notify(id, n);
            } catch (Exception ignored) {
            }
        }
        playSound(c, soundRes);
    }

    /** True when an alert posted now would actually reach the user. */
    static boolean canAlert(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;
        if (Build.VERSION.SDK_INT >= 24 && !nm.areNotificationsEnabled()) return false;
        NotificationChannel ch = nm.getNotificationChannel(alertChannel(c));
        if (ch != null && ch.getImportance() == NotificationManager.IMPORTANCE_NONE) return false;
        return true;
    }

    private static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(c, 0, i, flags);
    }

    /** Expanded status notification: the status text plus five one-tap command buttons. */
    private static RemoteViews statusButtons(Context c, String text) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.notif_status);
        v.setTextViewText(R.id.notif_text, text);
        Intent prox = new Intent(c, ProximityService.class);
        prox.setAction(ProximityService.ACTION_TOGGLE_PROX);
        v.setOnClickPendingIntent(R.id.nb_prox, PendingIntent.getForegroundService(c, 2, prox,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        // Highlight the buttons that match the last known state (door lock, automation on).
        java.util.Map<String, Object> rt = ProximityService.recentStatus();
        int lock = lockState(rt);
        // Depart: full colour while the climate it started is running; a tap then cancels it.
        boolean airOn = rt != null && BydApi.lng(rt.get("airRunState")) == 1;
        boolean departPending = isPending("depart") && !airOn;
        boolean cancelPending = isPending("depart_cancel") && airOn;
        v.setTextViewText(R.id.nb_depart, departPending ? "출차\n보내는 중…"
                : cancelPending ? "출차 취소\n보내는 중…"
                : airOn ? "출차 준비됨\n눌러서 취소" : "출차\n준비하기");
        v.setOnClickPendingIntent(R.id.nb_depart, BaseActionWidgetProvider.notifClick(c,
                airOn ? WidgetDepartCancel.class : WidgetDepart.class));
        mark(v, R.id.nb_depart, departPending || cancelPending, airOn);
        // One door button: it shows the current state and a tap sends the opposite.
        // Only a car known to be locked is opened; otherwise the tap locks (the safe side).
        // "Sending" ends as soon as the car reports the state that was asked for.
        boolean doorPending = (isPending("lock") && lock != 2) || (isPending("unlock") && lock != 1);
        v.setTextViewText(R.id.nb_door, doorPending ? "문\n보내는 중…"
                : lock == 2 ? "문 잠김\n눌러서 열기"
                : lock == 1 ? "문 열림\n눌러서 잠금" : "문 상태 모름\n눌러서 잠금");
        v.setOnClickPendingIntent(R.id.nb_door, BaseActionWidgetProvider.notifClick(c,
                lock == 2 ? WidgetUnlock.class : WidgetLock.class));
        mark(v, R.id.nb_door, doorPending, lock == 2);
        boolean proxOn = Prefs.proxEnabled(c);
        v.setTextViewText(R.id.nb_prox, proxOn ? "근접 자동화\n켜짐" : "근접 자동화\n꺼짐");
        mark(v, R.id.nb_prox, false, proxOn);
        return v;
    }

    /** Button whose command is being sent (shown in a half-way colour), and until when. */
    private static volatile String pendingAction = "";
    private static volatile long pendingUntilMs = 0;

    static void setPending(String actionId, long forMs) {
        pendingAction = actionId == null ? "" : actionId;
        pendingUntilMs = System.currentTimeMillis() + forMs;
    }

    static void clearPending(String actionId) {
        if (pendingAction.equals(actionId)) pendingAction = "";
    }

    private static boolean isPending(String actionId) {
        return pendingAction.equals(actionId) && System.currentTimeMillis() < pendingUntilMs;
    }

    /** Full colour = the car is in that state, half-way = pressed and being sent, dark = off. */
    private static void mark(RemoteViews v, int id, boolean pending, boolean active) {
        v.setInt(id, "setBackgroundResource", pending ? R.drawable.notif_btn_pending
                : active ? R.drawable.notif_btn_on : R.drawable.widget_bg);
        v.setTextColor(id, active || pending ? 0xFFFFFFFF : 0xFF9FB4C6);
    }

    /** 0 unknown, 1 any door unlocked, 2 all four doors locked. */
    private static int lockState(java.util.Map<String, Object> rt) {
        if (rt == null) return 0;
        String[] keys = {"leftFrontDoorLock", "rightFrontDoorLock", "leftRearDoorLock", "rightRearDoorLock"};
        int locked = 0;
        for (String k : keys) {
            long x = BydApi.lng(rt.get(k));
            if (x == 1) return 1;
            if (x == 2) locked++;
        }
        return locked == 4 ? 2 : 0;
    }

    static Notification buildStatus(Context c, String text, boolean showClear) {
        Notification.Builder b = new Notification.Builder(c, CH_STATUS)
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("씨라이언7 리모컨")
                .setContentText(text)
                .setStyle(new Notification.DecoratedCustomViewStyle())
                .setCustomBigContentView(statusButtons(c, text))
                .setContentIntent(openApp(c))
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (showClear) {
            Intent clear = new Intent(c, ProximityService.class);
            clear.setAction(ProximityService.ACTION_CLEAR_ALERTS);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getService(c, 1, clear, flags);
            b.addAction(new Notification.Action.Builder(
                    android.R.drawable.ic_menu_close_clear_cancel, "알림 지우기", pi).build());
        }
        return b.build();
    }

    static void updateStatus(Context c, String text, boolean showClear) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        try {
            nm.notify(ID_STATUS, buildStatus(c, text, showClear));
        } catch (Exception ignored) {
        }
    }

    static void updateStatus(Context c, String text) {
        updateStatus(c, text, false);
    }

    /** Post an alert. Returns true only when it was actually delivered. */
    static boolean alert(Context c, int id, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return false;
        ensureChannels(c);
        if (!canAlert(c)) return false;
        try {
            Notification n = new Notification.Builder(c, alertChannel(c))
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setStyle(new Notification.BigTextStyle().bigText(text))
                    .setContentIntent(openApp(c))
                    .setAutoCancel(true)
                    .build();
            nm.notify(id, n);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
