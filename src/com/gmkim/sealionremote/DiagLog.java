package com.gmkim.sealionremote;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Diagnostic log kept in the app's private storage, so a problem seen during the
 * day can be analysed afterwards. Holds no login, PIN or vehicle number; the user
 * shares the file only by choosing to send it from the settings screen.
 */
final class DiagLog {
    private static final String FILE = "diag.log";
    private static final long MAX_BYTES = 1500000L;

    private DiagLog() {
    }

    static File file(Context c) {
        return new File(c.getFilesDir(), FILE);
    }

    static synchronized void log(Context c, String tag, String msg) {
        if (c == null) return;
        try {
            File f = file(c);
            if (f.length() > MAX_BYTES) trim(f);
            String line = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(new Date())
                    + " " + tag + " " + (msg == null ? "" : msg.replace('\n', ' ')) + "\n";
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write(line.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    /** Keep the newer half, starting at a line boundary. */
    private static void trim(File f) throws Exception {
        byte[] keep;
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long from = r.length() - MAX_BYTES / 2;
            r.seek(from);
            keep = new byte[(int) (r.length() - from)];
            r.readFully(keep);
        }
        int nl = 0;
        while (nl < keep.length && keep[nl] != '\n') nl++;
        try (FileOutputStream out = new FileOutputStream(f, false)) {
            if (nl + 1 < keep.length) out.write(keep, nl + 1, keep.length - nl - 1);
        }
    }

    static synchronized void clear(Context c) {
        try {
            file(c).delete();
        } catch (Exception ignored) {
        }
    }

    /** One line describing the app, phone and settings; written before the log is shared. */
    static void logEnvironment(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("app=").append(Updater.currentVersionName(c));
        sb.append(" android=").append(Build.VERSION.RELEASE).append("(").append(Build.VERSION.SDK_INT).append(")");
        sb.append(" phone=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL);
        sb.append(" prox=").append(Prefs.proxEnabled(c)).append(" dry=").append(Prefs.proxDryRun(c));
        sb.append(" open=").append(Prefs.proxOpenRssi(c)).append(" lock=").append(Prefs.proxLockRssi(c));
        sb.append(" grace=").append(Prefs.proxGraceSec(c)).append("s confirm=").append(Prefs.proxConfirmMs(c));
        sb.append("ms lost=").append(Prefs.proxLostSec(c)).append("s");
        sb.append(" device=").append(Prefs.proxDeviceAddr(c).isEmpty() ? "none" : "set");
        sb.append(" notifBg=").append(Prefs.notifBg(c)).append(" refresh=").append(Prefs.autoRefresh(c))
                .append(" btReconnect=").append(Prefs.proxBtReconnect(c))
                .append(" holdCarAudio=").append(Prefs.proxHoldOnCarAudio(c))
                .append(" carAudio=").append(Prefs.carAudioAddr(c).isEmpty() ? "auto" : "set");
        sb.append(" locFine=").append(granted(c, "android.permission.ACCESS_FINE_LOCATION"));
        if (Build.VERSION.SDK_INT >= 29) {
            sb.append(" locBg=").append(granted(c, "android.permission.ACCESS_BACKGROUND_LOCATION"));
        }
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            if (pm != null) sb.append(" battOptOff=").append(pm.isIgnoringBatteryOptimizations(c.getPackageName()));
        } catch (Exception ignored) {
        }
        sb.append(" service=").append(ProximityService.running).append(" state=").append(ProximityService.proxState);
        log(c, "env", sb.toString());
    }

    private static boolean granted(Context c, String perm) {
        try {
            return c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }
}
