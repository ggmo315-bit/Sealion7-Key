package com.gmkim.sealionremote;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Foreground service: persistent status notification, periodic status refresh with
 * state warnings (battery low / door-window open), and BLE proximity automation
 * (approach → unlock, leave → lock) using the car's Bluetooth signal strength.
 */
public class ProximityService extends Service {

    public static final String ACTION_START = "start";
    public static final String ACTION_STOP = "stop";
    public static final String ACTION_CLEAR_ALERTS = "clear_alerts";
    /** Alarm wake-up so the signal-loss check also runs while the phone sleeps. */
    public static final String ACTION_WATCHDOG = "watchdog";
    /** Status notification button: turn proximity automation on or off. */
    public static final String ACTION_TOGGLE_PROX = "toggle_prox";
    /** Run a widget / notification button command (EXTRA_RUN_ID) inside the service. */
    public static final String ACTION_RUN = "run";
    public static final String EXTRA_RUN_ID = "run_id";
    private final AtomicInteger buttonRuns = new AtomicInteger();
    /** An automatic lock the car did not confirm is sent again: an open car is the worse outcome. */
    private static final int LOCK_FAIL_RETRIES = 2;
    private static final long LOCK_FAIL_RETRY_DELAY_MS = 20000L;
    /** Set when the start comes from the visible app (not boot/update/alarm). */
    public static final String EXTRA_FROM_APP = "from_app";
    private static final long SILENT_SCAN_RESTART_MS = 30000L;
    /** elapsedRealtime when the current scan was started (BLE thread only). */
    private long scanStartedAt = 0;

    /** True while the foreground service is running (shown in the app UI). */
    public static volatile boolean running = false;

    // Live diagnostics for the settings screen.
    public static volatile String proxState = "꺼짐";
    public static volatile int lastRssi = 0;
    public static volatile long lastRssiAtMs = 0;
    public static volatile int alertCount = 0;
    public static volatile String lastAlertText = "";
    /** Latest good status snapshot, shared with the app screen in the same process. */
    private static volatile Map<String, Object> lastStatus;
    public static volatile long lastStatusAtMs = 0;
    private static final long STATUS_MAX_AGE_MS = 5L * 60L * 1000L;

    /** The shared snapshot, or null when it is too old to be shown as the current state. */
    public static Map<String, Object> recentStatus() {
        return System.currentTimeMillis() - lastStatusAtMs <= STATUS_MAX_AGE_MS ? lastStatus : null;
    }

    /** Live instance, used only to invalidate an in-flight session on logout/demo. */
    private static volatile ProximityService instance;

    // ---- signal survey: every packet is recorded with the place the user says they are at,
    // and no door command is sent meanwhile.
    private static volatile long measureUntilMs = 0;
    private static volatile String measureLabel = "";
    static volatile int measureCount = 0;
    static volatile int measureLastRssi = 0;
    static volatile long measureLastAtMs = 0;

    static boolean measuring() {
        return System.currentTimeMillis() < measureUntilMs;
    }

    static void measureMark(Context c, String label) {
        if (!measuring()) {
            measureCount = 0;
            DiagLog.logEnvironment(c);
        }
        measureUntilMs = System.currentTimeMillis() + 15L * 60L * 1000L;
        measureLabel = label;
        DiagLog.log(c, "m", "MARK " + label + " packets=" + measureCount);
    }

    static void measureStop(Context c) {
        if (measuring()) DiagLog.log(c, "m", "END packets=" + measureCount);
        measureUntilMs = 0;
    }

    /** A failed automatic unlock (car asleep / not confirmed) is tried again this often. */
    private static final int UNLOCK_FAIL_RETRIES = 2;
    private static final long UNLOCK_FAIL_RETRY_DELAY_MS = 4000L;

    /** A queued unlock older than this is never sent. */
    private static final long UNLOCK_MAX_AGE_MS = 15000L;
    /** Locks may wait longer behind a slow request: dropping one leaves the car open. */
    private static final long LOCK_MAX_AGE_MS = 120000L;
    private static final long WATCHDOG_INTERVAL_MS = 5000L;
    /** A lock that could not be sent (no network) is tried again: locking twice is harmless. */
    private static final int LOCK_RETRIES = 2;
    private static final long LOCK_RETRY_DELAY_MS = 8000L;
    private static final long WAKE_FOR_ACTION_MS = LOCK_MAX_AGE_MS + 90000L;

    private PowerManager.WakeLock wakeLock;
    /** elapsedRealtime of the pending wake alarm (BLE thread only). */
    private long wakeAlarmAt = 0;

    private HandlerThread bleThread, netThread;
    private Handler bleH, netH;
    private BluetoothLeScanner scanner;
    private ScanCallback scanCallback;
    private boolean bleScanning = false;
    private String scanAddr = "";
    private boolean btReceiverRegistered = false;

    private BydApi api;
    private String vin = "", energyType = "0", pinHash = "";
    private String sessionEmail = "";
    private volatile boolean tablesLoaded = false;

    private final ProximityLogic logic = new ProximityLogic();
    private long lastUnlockAt = 0;
    private final AtomicInteger actionGen = new AtomicInteger();
    private volatile Runnable pendingProx;
    private String lastConfigSig = "";
    private volatile String statusLine = "상태 확인 중...";

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) return;
            final int st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            diag("bluetooth state=" + st);
            Handler h = bleH;
            if (h == null) return;
            h.post(() -> {
                if (st == BluetoothAdapter.STATE_ON) {
                    bleScanning = false;
                    refreshBle();
                    if (btCycling) {
                        btCycling = false;
                        // We switched it off ourselves a moment ago: still next to the car.
                        if (bleScanning) logic.keepNearAfterRestart(SystemClock.elapsedRealtime());
                        diag("bt reconnect: bluetooth back on, scanning=" + bleScanning);
                        h.postDelayed(ProximityService.this::logBtProfiles, 15000L);
                    }
                } else if (btCycling && st == BluetoothAdapter.STATE_OFF) {
                    stopBle();
                    boolean ok = false;
                    try {
                        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
                        ok = bm != null && bm.getAdapter() != null && bm.getAdapter().enable();
                    } catch (Exception e) {
                        diag("bt reconnect: enable failed " + e);
                    }
                    diag("bt reconnect: bluetooth off, enable=" + ok);
                } else if (st == BluetoothAdapter.STATE_TURNING_OFF || st == BluetoothAdapter.STATE_OFF) {
                    // Bluetooth off is never a departure: stop and forget the near state.
                    stopBle();
                    updateStatusLine("● 실행 중 · 근접 자동화: 블루투스 꺼짐");
                }
            });
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        diag("onCreate");
        logLastExit();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        if (!(prev instanceof CrashLogger)) Thread.setDefaultUncaughtExceptionHandler(new CrashLogger(this, prev));
        Notifier.ensureChannels(this);
        bleThread = new HandlerThread("sealion-ble");
        bleThread.start();
        bleH = new Handler(bleThread.getLooper());
        netThread = new HandlerThread("sealion-net");
        netThread.start();
        netH = new Handler(netThread.getLooper());
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sealionremote:proximity");
                wakeLock.setReferenceCounted(false);
            }
        } catch (Exception ignored) {
        }
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad != null) {
                ad.getProfileProxy(this, profileListener, android.bluetooth.BluetoothProfile.HEADSET);
                ad.getProfileProxy(this, profileListener, android.bluetooth.BluetoothProfile.A2DP);
            }
        } catch (Exception e) {
            diag("car audio: profile proxy failed " + e);
        }
        try {
            IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
            registerReceiver(btReceiver, f);
            btReceiverRegistered = true;
        } catch (Exception ignored) {
        }
        bleH.postDelayed(watchdog, WATCHDOG_INTERVAL_MS);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Notifier.ensureChannels(this);
        // Always promote to foreground first: a service started via
        // startForegroundService() that stops without startForeground() is killed
        // on Android 8+ (ForegroundServiceDidNotStartInTimeException).
        if (instance == null) instance = this;
        startForeground(Notifier.ID_STATUS, Notifier.buildStatus(this, statusLine, alertCount > 0));
        String action = intent == null ? null : intent.getAction();
        if (!ACTION_WATCHDOG.equals(action) || !running) {
            diag("onStart action=" + action + " fromApp="
                    + (intent != null && intent.getBooleanExtra(EXTRA_FROM_APP, false)) + " running=" + running);
        }
        if (ACTION_CLEAR_ALERTS.equals(action)) {
            alertCount = 0;
            lastAlertText = "";
            refreshStatusNotification();
            return START_STICKY;
        }
        if (ACTION_WATCHDOG.equals(action) && running && bleH != null) {
            // Handler timers stop in deep sleep, so the alarm runs the check instead.
            holdAwake(10000L);
            bleH.post(() -> {
                diag("wake alarm: silent for "
                        + (lastRssiAtMs == 0 ? -1 : (System.currentTimeMillis() - lastRssiAtMs) / 1000) + "s st=" + logic.state());
                wakeAlarmAt = 0;
                watchdogCheck();
            });
            return START_STICKY;
        }
        if (ACTION_TOGGLE_PROX.equals(action)) toggleProximity();
        if (ACTION_RUN.equals(action)) {
            String id = intent.getStringExtra(EXTRA_RUN_ID);
            if (id != null) runButtonCommand(id);
            if (running) return START_STICKY;
        }
        boolean stopAction = ACTION_STOP.equals(action);
        boolean want = !stopAction
                && Prefs.hasAccount(this)
                && (Prefs.proxEnabled(this) || Prefs.notifBg(this));
        if (!want) {
            running = false;
            actionGen.incrementAndGet();
            cancelPendingAction();
            stopBle();
            if (buttonRuns.get() > 0 && !stopAction) {
                // Only here to run a widget command: stay until it has finished.
                Notifier.updateStatus(this, "명령 실행 중…");
                return START_NOT_STICKY;
            }
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        if (!statusLine.startsWith("●")) statusLine = "● 실행 중 · " + statusLine;
        refreshStatusNotification();
        String sig = configSignature();
        if (!sig.equals(lastConfigSig)) {
            lastConfigSig = sig;
            actionGen.incrementAndGet();
            cancelPendingAction();
            logic.resetToUnknown();
        }
        netH.removeCallbacks(statusTick);
        netH.post(statusTick);
        final boolean fromApp = intent != null && intent.getBooleanExtra(EXTRA_FROM_APP, false);
        if (bleH != null) {
            bleH.post(() -> {
                if (fromApp) restartSilentScan();
                refreshBle();
            });
        } else refreshBle();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        diag("onDestroy");
        running = false;
        instance = null;
        proxState = "꺼짐";
        alertCount = 0;
        lastAlertText = "";
        actionGen.incrementAndGet();
        cancelPendingAction();
        stopBle();
        releaseAwake();
        try {
            BluetoothAdapter ad = BluetoothAdapter.getDefaultAdapter();
            if (ad != null) {
                if (headsetProxy != null) ad.closeProfileProxy(android.bluetooth.BluetoothProfile.HEADSET, headsetProxy);
                if (a2dpProxy != null) ad.closeProfileProxy(android.bluetooth.BluetoothProfile.A2DP, a2dpProxy);
            }
        } catch (Exception ignored) {
        }
        headsetProxy = null;
        a2dpProxy = null;
        if (btReceiverRegistered) {
            try {
                unregisterReceiver(btReceiver);
            } catch (Exception ignored) {
            }
            btReceiverRegistered = false;
        }
        if (netH != null) netH.removeCallbacksAndMessages(null);
        if (bleH != null) bleH.removeCallbacksAndMessages(null);
        if (netThread != null) netThread.quitSafely();
        if (bleThread != null) bleThread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Drop the logged-in session and any queued proximity action (logout, demo, account change). */
    public static void invalidateSession() {
        lastStatus = null;
        lastStatusAtMs = 0;
        ProximityService s = instance;
        if (s == null) return;
        s.api = null;
        s.vin = "";
        s.pinHash = "";
        s.sessionEmail = "";
        s.actionGen.incrementAndGet();
        s.cancelPendingAction();
    }

    // ------------------------------------------------------------ helpers

    /** Last status line built from a complete answer; it ends with its own time. */
    private volatile String lastGoodLine = "";

    /** Result of the last button command, shown in the notification for a while. */
    private static volatile String lastResultText = "";
    private static volatile long lastResultAtMs = 0;

    static void showResult(String text) {
        lastResultText = text == null ? "" : text;
        lastResultAtMs = System.currentTimeMillis();
    }

    private void updateStatusLine(String line) {
        statusLine = line.startsWith("●") ? line : "● 실행 중 · " + line;
        refreshStatusNotification();
    }

    private String notificationText() {
        String base = statusLine;
        if (!lastResultText.isEmpty() && System.currentTimeMillis() - lastResultAtMs < 180000L) {
            base = "▶ " + lastResultText + " (" + timeStr(lastResultAtMs) + ")\n" + base;
        }
        if (Prefs.proxEnabled(this)) {
            // Show what the automation really sees, so a problem is visible at a glance.
            base += "\n" + (Prefs.proxDryRun(this) ? "근접 시험(알림만): " : "근접 자동화: ") + proxState;
            if (bleScanning && lastRssiAtMs > 0 && System.currentTimeMillis() - lastRssiAtMs < 30000L) {
                base += " · " + lastRssi + " dBm";
            }
        }
        if (alertCount > 0) base += " · 알림 " + alertCount + "건";
        if (!lastAlertText.isEmpty()) base += "\n" + lastAlertText;
        return base;
    }

    private void refreshStatusNotification() {
        Notifier.updateStatus(this, notificationText(), alertCount > 0);
    }

    /**
     * Alerts are no longer separate notifications: they increment the count shown in
     * the single ongoing status notification and play the remote-starter chirp.
     */
    private boolean notifyAlert(String title, String text) {
        return notifyAlert(title, text, R.raw.remote_start);
    }

    private boolean notifyAlert(String title, String text, int soundRes) {
        if (!Notifier.canAlert(this)) return false;
        alertCount++;
        lastAlertText = title + ": " + text + " (" + timeStr(System.currentTimeMillis()) + ")";
        Notifier.playSound(this, soundRes);
        refreshStatusNotification();
        return true;
    }

    /**
     * Report a command result from the UI (even when the screen is off, the single status
     * notification shows what happened and the matching sound plays).
     */
    public static void announceCommand(Context c, String text, int soundRes) {
        ProximityService s = instance;
        if (s != null && running) {
            s.lastAlertText = "최근 동작: " + text + " (" + s.timeStr(System.currentTimeMillis()) + ")";
            s.refreshStatusNotification();
            // Read the car again soon, so the highlighted buttons follow the command.
            Handler h = s.netH;
            if (h != null) {
                h.removeCallbacks(s.statusTick);
                h.postDelayed(s.statusTick, 4000L);
            }
            Notifier.playSound(c, soundRes);
        } else {
            Notifier.alertWithSound(c, Notifier.ID_CMD, "씨라이언7 리모컨", text, soundRes);
        }
    }

    /** Redraw the status notification (button colours) from any thread. */
    public static void refreshNotification() {
        ProximityService s = instance;
        if (s == null || !running) return;
        s.refreshStatusNotification();
        // Draw once more after the half-way colour has run out.
        Handler h = s.netH;
        if (h != null) h.postDelayed(s::refreshStatusNotification, 13000L);
    }

    // ---- the car's phone-audio connection (calls/music): connected means the driver is in the car
    private volatile android.bluetooth.BluetoothProfile headsetProxy, a2dpProxy;
    /** Held automatic locks in a row, with no strong signal in between. */
    private int heldLocks = 0;
    /** A phone that keeps walking away is locked anyway after this many held tries. */
    private static final int HELD_LOCKS_MAX = 4;

    private final android.bluetooth.BluetoothProfile.ServiceListener profileListener =
            new android.bluetooth.BluetoothProfile.ServiceListener() {
                @Override
                public void onServiceConnected(int profile, android.bluetooth.BluetoothProfile proxy) {
                    if (profile == android.bluetooth.BluetoothProfile.HEADSET) headsetProxy = proxy;
                    else if (profile == android.bluetooth.BluetoothProfile.A2DP) a2dpProxy = proxy;
                }

                @Override
                public void onServiceDisconnected(int profile) {
                    if (profile == android.bluetooth.BluetoothProfile.HEADSET) headsetProxy = null;
                    else if (profile == android.bluetooth.BluetoothProfile.A2DP) a2dpProxy = null;
                }
            };

    /** Test hook: overrides the real lookup when not null. */
    static volatile Boolean carAudioForTest = null;

    /** 1 = the phone's calls/music are connected to the car, 0 = not, -1 = cannot tell. */
    private int carAudioState() {
        Boolean forced = carAudioForTest;
        if (forced != null) return forced ? 1 : 0;
        android.bluetooth.BluetoothProfile[] proxies = {headsetProxy, a2dpProxy};
        String want = Prefs.carAudioAddr(this);
        boolean asked = false;
        try {
            for (android.bluetooth.BluetoothProfile p : proxies) {
                if (p == null) continue;
                asked = true;
                for (BluetoothDevice d : p.getConnectedDevices()) {
                    if (!want.isEmpty()) {
                        if (want.equalsIgnoreCase(d.getAddress())) return 1;
                    } else {
                        String name = d.getName();
                        if (name != null && name.toUpperCase(Locale.US).contains("BYD")) return 1;
                    }
                }
            }
        } catch (Exception e) {
            diag("car audio: lookup failed " + e);
            return -1;
        }
        return asked ? 0 : -1;
    }

    /** After an automatic unlock, wait this long before checking the phone-audio connection. */
    private static final long BT_CHECK_DELAY_MS = 10000L;

    /** True while we switch Bluetooth off and on ourselves (BLE thread only). */
    private boolean btCycling = false;

    /**
     * Experimental. A remote-started car does not connect phone calls/music by itself,
     * and an app may not open that connection directly. Switching Bluetooth off and on
     * makes the phone try its paired devices again.
     */
    private void cycleBluetoothForReconnect() {
        if (btCycling) return;
        try {
            BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
            final BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
            if (ad == null || !ad.isEnabled()) return;
            if (carAudioState() == 1
                    || ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET)
                    == android.bluetooth.BluetoothProfile.STATE_CONNECTED
                    || ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.A2DP)
                    == android.bluetooth.BluetoothProfile.STATE_CONNECTED) {
                diag("bt reconnect: not needed, phone audio is connected");
                return;
            }
            btCycling = true;
            boolean ok = ad.disable();
            diag("bt reconnect: disable=" + ok);
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 차 블루투스 다시 연결 시도 (껐다 켜기)");
            if (!ok) {
                btCycling = false;
                return;
            }
            // Never leave Bluetooth off: make sure it is on again shortly.
            bleH.postDelayed(() -> {
                try {
                    if (!ad.isEnabled()) {
                        boolean on = ad.enable();
                        diag("bt reconnect: safety enable=" + on);
                        if (!on) notifyAlert("블루투스를 다시 켜 주세요",
                                "차 블루투스 다시 연결 중 블루투스를 켜지 못했어요.", R.raw.snd_fail);
                    }
                } catch (Exception e) {
                    diag("bt reconnect: safety enable failed " + e);
                }
                if (btCycling && ad.isEnabled() && !bleScanning) {
                    btCycling = false;
                    refreshBle();
                }
            }, 10000L);
        } catch (Exception e) {
            btCycling = false;
            diag("bt reconnect: failed " + e);
        }
    }

    private void logBtProfiles() {
        try {
            BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
            BluetoothAdapter ad = bm.getAdapter();
            int hs = ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.HEADSET);
            int a2 = ad.getProfileConnectionState(android.bluetooth.BluetoothProfile.A2DP);
            diag("bt reconnect: after 15s headset=" + hs + " a2dp=" + a2 + " (2 = connected)");
            boolean ok = hs == android.bluetooth.BluetoothProfile.STATE_CONNECTED
                    || a2 == android.bluetooth.BluetoothProfile.STATE_CONNECTED;
            String t = timeStr(System.currentTimeMillis());
            Prefs.appendAction(this, t + (ok ? " 차 블루투스 연결됨 (다시 연결 후)" : " 차 블루투스 다시 연결 실패"));
            showResult(ok ? "차 블루투스 연결됨" : "차 블루투스 연결 안 됨 — 직접 연결해 주세요");
            refreshStatusNotification();
        } catch (Exception e) {
            diag("bt reconnect: profile check failed " + e);
        }
    }

    private void runButtonCommand(final String id) {
        buttonRuns.incrementAndGet();
        holdAwake(WAKE_FOR_ACTION_MS);
        final Context app = getApplicationContext();
        new Thread(() -> {
            boolean ok = false;
            try {
                ok = WidgetExecutor.run(app, id);
            } catch (Throwable t) {
                DiagLog.log(app, "btn", id + " crashed: " + t);
            } finally {
                // After a success keep the half-way colour until the car's new state is read.
                if (ok) Notifier.setPending(id, 12000L);
                else Notifier.clearPending(id);
                refreshNotification();
                final int left = buttonRuns.decrementAndGet();
                new Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (left == 0 && !running) {
                        stopForeground(true);
                        stopSelf();
                    }
                });
            }
        }, "sealion-button").start();
    }

    /** Why the app last stopped (Android 11+): tells a crash from the system killing it. */
    private void logLastExit() {
        if (android.os.Build.VERSION.SDK_INT < 30) return;
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            List<android.app.ApplicationExitInfo> l = am.getHistoricalProcessExitReasons(getPackageName(), 0, 2);
            for (android.app.ApplicationExitInfo x : l) {
                diag("last exit reason=" + x.getReason() + " importance=" + x.getImportance()
                        + " at=" + timeStr(x.getTimestamp()) + " desc=" + x.getDescription());
            }
        } catch (Exception ignored) {
        }
    }

    /** Notification button: flip proximity automation, keeping the notification itself. */
    private void toggleProximity() {
        boolean on = !Prefs.proxEnabled(this);
        String t = timeStr(System.currentTimeMillis());
        if (on) {
            // Turning it on can end in the car unlocking: not from a locked phone.
            android.app.KeyguardManager km = (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                lastAlertText = "근접 자동화: 폰 잠금을 풀고 눌러 주세요 (" + t + ")";
                Notifier.playSound(this, R.raw.snd_fail);
                diag("toggle prox refused: phone locked");
                return;
            }
        }
        Prefs.setProxEnabled(this, on);
        // Without this, turning it off could stop the service and remove the button.
        Prefs.setNotifBg(this, true);
        if (!on) Prefs.setProxSnoozeUntil(this, 0);
        lastAlertText = "최근 동작: 근접 자동화 " + (on ? "켬" : "끔") + " (" + t + ")";
        Prefs.appendAction(this, t + " 근접 자동화 " + (on ? "켬" : "끔") + " (알림 버튼)");
        Notifier.playSound(this, R.raw.snd_ok);
    }

    /** Writes an uncaught exception to the diagnostic log before the app goes down. */
    private static final class CrashLogger implements Thread.UncaughtExceptionHandler {
        private final Context app;
        private final Thread.UncaughtExceptionHandler next;

        CrashLogger(Context c, Thread.UncaughtExceptionHandler next) {
            this.app = c.getApplicationContext();
            this.next = next;
        }

        @Override
        public void uncaughtException(Thread t, Throwable e) {
            try {
                StringBuilder sb = new StringBuilder(String.valueOf(e));
                StackTraceElement[] st = e.getStackTrace();
                for (int i = 0; i < st.length && i < 8; i++) sb.append(" | ").append(st[i]);
                DiagLog.log(app, "crash", t.getName() + ": " + sb);
            } catch (Throwable ignored) {
            }
            if (next != null) next.uncaughtException(t, e);
        }
    }

    private void diag(String msg) {
        DiagLog.log(this, "svc", msg);
    }

    private String configSignature() {
        return (Prefs.proxEnabled(this) ? "1" : "0")
                + "|" + (Prefs.proxDryRun(this) ? "1" : "0")
                + "|" + Prefs.proxDeviceAddr(this)
                + "|" + Prefs.proxOpenRssi(this)
                + "|" + Prefs.proxLockRssi(this)
                + "|" + Prefs.proxGraceSec(this)
                + "|" + Prefs.proxConfirmMs(this)
                + "|" + Prefs.proxLostSec(this);
    }

    private void ensureTables() throws Exception {
        if (tablesLoaded) return;
        synchronized (Bangcle.class) {
            if (!tablesLoaded) {
                Bangcle.load(getAssets().open("bangcle_tables.bin"));
                tablesLoaded = true;
            }
        }
    }

    private Map<String, Object> pickVehicle(List<Map<String, Object>> vs) {
        if (vs.size() == 1) return vs.get(0);
        String saved = Prefs.selectedVin(this);
        if (!saved.isEmpty()) {
            for (Map<String, Object> m : vs) {
                if (saved.equals(BydApi.s(m.get("vin")))) return m;
            }
        }
        return null;
    }

    private void ensureSession() throws Exception {
        ensureTables();
        if (!Prefs.hasAccount(this)) {
            api = null;
            sessionEmail = "";
            throw new Exception("로그인 정보가 없어요");
        }
        String email = Prefs.email(this), pw = Prefs.password(this);
        if (api != null && api.isLoggedIn() && email.equals(sessionEmail)) return;
        if (email.isEmpty() || pw.isEmpty()) throw new Exception("로그인 정보가 없어요");
        String pin = Prefs.pin(this);
        if (pin.isEmpty()) throw new Exception("제어 PIN이 저장되어 있지 않아요");
        BydApi a = new BydApi(email, pw);
        Country.byKey(Prefs.country(this)).applyTo(a);
        a.login();
        List<Map<String, Object>> vs = a.getVehicles();
        if (vs.isEmpty()) throw new Exception("계정에 차량이 없어요");
        Map<String, Object> chosen = pickVehicle(vs);
        if (chosen == null) throw new Exception("차량을 선택해 주세요");
        vin = BydApi.s(chosen.get("vin"));
        energyType = BydApi.normalizeEnergy(BydApi.s(chosen.get("energyType")));
        pinHash = Crypto.md5Hex(pin);
        sessionEmail = email;
        api = a;
    }

    private Map<String, Object> climateParams() {
        int temp = Prefs.climateTemp(this);
        int scale = (int) Math.round(temp - 14.0);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mainSettingTemp", scale);
        p.put("copilotSettingTemp", scale);
        p.put("cycleMode", Prefs.climateCycle(this));
        p.put("timeSpan", Prefs.climateDuration(this));
        p.put("remoteMode", 4);
        p.put("airAccuracy", 1);
        p.put("airConditioningMode", 1);
        p.put("airSet", null);
        return p;
    }


    /**
     * Send one command. There is deliberately no automatic re-send here: a
     * session error raised while polling must not duplicate a command that may
     * already have reached the car.
     */
    private BydApi.CommandResult command(String type, Map<String, Object> params) throws Exception {
        try {
            return commandOnce(type, params);
        } catch (BydApi.ApiException e) {
            if (!worthFreshLogin(e)) throw e;
            restartSession(type, "code=" + e.code);
        } catch (java.security.GeneralSecurityException e) {
            // The answer could not be decrypted: the session keys are stale.
            restartSession(type, e.getClass().getSimpleName());
        }
        return commandOnce(type, params);
    }

    private BydApi.CommandResult commandOnce(String type, Map<String, Object> params) throws Exception {
        ensureSession();
        if (!api.commandsEnabled()) PinGuard.verify(this, api, vin, pinHash);
        return api.command(vin, type, params, pinHash);
    }

    /**
     * A server error on the request that starts a command (so the car did nothing yet):
     * log in from scratch, which is what restarting the app does, and send it once more.
     * Never for a wrong PIN or login (that could lock the account), and not for a car
     * that is asleep or busy, which a new login does not change.
     */
    private static boolean worthFreshLogin(BydApi.ApiException e) {
        if (!"/control/remoteControl".equals(e.endpoint)) return false;
        String c = e.code == null ? "" : e.code;
        return !(c.equals("6002") || c.equals("6024") || c.equals("1001") || c.equals("3002")
                || c.equals("5005") || c.equals("5006") || c.equals("5011"));
    }

    private void restartSession(String type, String why) {
        diag("command " + type + " server error (" + why + "): fresh login, one more try");
        Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 서버 오류: 다시 로그인해서 한 번 더 시도");
        api = null;
        sessionEmail = "";
    }

    private String timeStr(long ms) {
        return new SimpleDateFormat("HH:mm", Locale.KOREA).format(new Date(ms));
    }

    // -------------------------------------------------------- status poll

    private final Runnable statusTick = new Runnable() {
        @Override
        public void run() {
            doStatusRefresh();
            int sec = Prefs.autoRefresh(ProximityService.this);
            if (sec <= 0) sec = 60;
            if (sec < 15) sec = 15;
            Handler h = netH;
            if (h != null) h.postDelayed(this, sec * 1000L);
        }
    };

    private void doStatusRefresh() {
        doStatusRefresh(0);
    }

    private void doStatusRefresh(int attempt) {
        if (!Prefs.hasAccount(this)) {
            stopSelf();
            return;
        }
        try {
            ensureSession();
            api.skipPoll = false;
            Map<String, Object> rt = api.realtime(vin, energyType);
            if (BydApi.isRealtimeReady(rt)) {
                lastStatus = rt;
                lastStatusAtMs = System.currentTimeMillis();
                lastGoodLine = formatLine(rt);
                updateStatusLine("● 실행 중 · " + lastGoodLine);
            } else if (!lastGoodLine.isEmpty()) {
                // The car did not answer in time (asleep or busy): an empty answer
                // must not replace what is known with "offline · 0% · 0km".
                updateStatusLine("● 실행 중 · " + lastGoodLine + " 기준 (차 응답 대기)");
            } else {
                updateStatusLine("● 실행 중 · 차 응답 대기 중");
            }
            diag("status ok lock=" + lockText(rt) + " air=" + BydApi.lng(rt.get("airRunState"))
                    + " online=" + BydApi.lng(rt.get("onlineState")) + " ready=" + BydApi.isRealtimeReady(rt)
                    + " gear=" + BydApi.s(rt.get("powerGear")) + " speed=" + BydApi.s(rt.get("speed")));
            if (Prefs.notifAlerts(this)) evaluateAlerts(rt);
        } catch (Exception e) {
            if (!Prefs.hasAccount(this)) {
                stopSelf();
                return;
            }
            diag("status error attempt=" + attempt + " " + e.getClass().getSimpleName() + ": " + e.getMessage());
            if (attempt == 0) {
                // The long-lived background session can go stale server-side even
                // though local tokens still exist. Drop it and log in fresh once,
                // the same thing reopening the app does.
                api = null;
                sessionEmail = "";
                doStatusRefresh(1);
                return;
            }
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 상태 확인 실패: " + why);
            updateStatusLine("● 실행 중 · 상태 확인 실패");
        }
    }

    private String formatLine(Map<String, Object> rt) {
        if (rt == null || rt.isEmpty()) return "상태 없음";
        StringBuilder sb = new StringBuilder();
        long online = BydApi.lng(rt.get("onlineState"));
        if (online == 0) sb.append("오프라인 · ");
        String lock = lockText(rt);
        sb.append(lock).append(" · ");
        double soc = BydApi.dbl(rt.get("elecPercent"));
        if (Double.isNaN(soc)) soc = BydApi.dbl(rt.get("powerBattery"));
        if (!Double.isNaN(soc) && soc >= 0) sb.append((int) Math.round(soc)).append("% · ");
        double range = BydApi.dbl(rt.get("enduranceMileage"));
        if (Double.isNaN(range)) range = BydApi.dbl(rt.get("evEndurance"));
        if (!Double.isNaN(range) && range >= 0) sb.append((int) Math.round(range)).append("km · ");
        sb.append(timeStr(System.currentTimeMillis()));
        return sb.toString();
    }

    /** Only report "잠김" when all four door locks are explicitly locked. */
    private String lockText(Map<String, Object> rt) {
        String[] keys = {"leftFrontDoorLock", "rightFrontDoorLock", "leftRearDoorLock", "rightRearDoorLock"};
        int locked = 0, unlocked = 0;
        for (String k : keys) {
            long v = BydApi.lng(rt.get(k));
            if (v == 2) locked++;
            else if (v == 1) unlocked++;
        }
        if (unlocked > 0) return "열림";
        if (locked == 4) return "잠김";
        return "잠금 미확인";
    }

    // -------------------------------------------------------- alerts

    private void evaluateAlerts(Map<String, Object> rt) {
        if (!BydApi.isRealtimeReady(rt)) return;
        double soc = BydApi.dbl(rt.get("elecPercent"));
        if (Double.isNaN(soc)) soc = BydApi.dbl(rt.get("powerBattery"));
        int th = Prefs.lowBatteryThreshold(this);
        boolean batt = th > 0 && !Double.isNaN(soc) && soc >= 0 && soc <= th;
        if (batt && !Prefs.alertBatteryOn(this)) {
            boolean posted = notifyAlert("배터리 낮음",
                    "배터리 " + (int) Math.round(soc) + "% (기준 " + th + "% 이하)");
            if (posted) Prefs.setAlertBatteryOn(this, true);
        } else if (!batt) {
            Prefs.setAlertBatteryOn(this, false);
        }

        String openDesc = openSummary(rt);
        boolean open = !openDesc.isEmpty();
        if (open && !Prefs.alertDoorOpenOn(this)) {
            boolean posted = notifyAlert("차 문·창문이 열려 있어요", openDesc);
            if (posted) Prefs.setAlertDoorOpenOn(this, true);
        } else if (!open) {
            Prefs.setAlertDoorOpenOn(this, false);
        }
    }

    private String openSummary(Map<String, Object> rt) {
        String[] doorKeys = {"leftFrontDoor", "rightFrontDoor", "leftRearDoor", "rightRearDoor", "trunkLid", "forehold"};
        String[] doorNames = {"운전석 문", "보조석 문", "뒤왼쪽 문", "뒤오른쪽 문", "트렁크", "프렁크"};
        String[] winKeys = {"leftFrontWindow", "rightFrontWindow", "leftRearWindow", "rightRearWindow", "skylight"};
        String[] winNames = {"운전석 창", "보조석 창", "뒤왼쪽 창", "뒤오른쪽 창", "선루프"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < doorKeys.length; i++) {
            if (BydApi.lng(rt.get(doorKeys[i])) == 1) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(doorNames[i]);
            }
        }
        for (int i = 0; i < winKeys.length; i++) {
            if (BydApi.lng(rt.get(winKeys[i])) == 2) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(winNames[i]);
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------- BLE proximity

    private void refreshBle() {
        if (!Prefs.proxEnabled(this)) {
            stopBle();
            return;
        }
        if (!Prefs.rssiConfigValid(this)) {
            stopBle();
            updateStatusLine("● 실행 중 · 근접 자동화: 열림/잠김 강도 간격이 "
                    + Prefs.RSSI_MIN_GAP + " dB 이상이어야 해요");
            return;
        }
        startBle();
    }

    /**
     * A scan started in the background (boot, app update) can stay silent because
     * Android gives it no results. When the app is opened and the running scan has
     * heard nothing, start it again from the foreground instead of trusting it.
     */
    private void restartSilentScan() {
        if (!bleScanning || !Prefs.proxEnabled(this)) return;
        long now = SystemClock.elapsedRealtime();
        if (now - scanStartedAt < SILENT_SCAN_RESTART_MS) return;
        if (lastRssiAtMs > 0 && System.currentTimeMillis() - lastRssiAtMs < SILENT_SCAN_RESTART_MS) return;
        if (logic.state() == ProximityLogic.STATE_NEAR) return;
        boolean wasFar = logic.state() == ProximityLogic.STATE_FAR;
        stopBle();
        refreshBle();
        if (bleScanning) {
            if (wasFar) logic.keepFarAfterRestart();
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 신호 없는 스캔을 다시 시작");
        }
    }

    private void startBle() {
        String addr = Prefs.proxDeviceAddr(this);
        if (addr == null || addr.isEmpty()) {
            proxState = "차 블루투스 기기를 선택해 주세요";
            updateStatusLine("● 실행 중 · 근접 자동화: 블루투스 기기 선택 필요");
            return;
        }
        if (bleScanning && addr.equalsIgnoreCase(scanAddr)) return;
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            // Without it Android delivers no scan results at all, silently.
            proxState = "위치 권한 필요 (앱 설정에서 허용)";
            refreshStatusNotification();
            return;
        }
        if (bleScanning) stopBle();
        BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
        if (ad == null || !ad.isEnabled()) {
            proxState = "블루투스 꺼짐";
            updateStatusLine("● 실행 중 · 근접 자동화: 블루투스 꺼짐");
            return;
        }
        try {
            scanner = ad.getBluetoothLeScanner();
        } catch (Exception e) {
            scanner = null;
        }
        if (scanner == null) {
            proxState = "스캐너 없음";
            return;
        }
        final String wantAddr = addr;
        scanCallback = new ScanCallback() {
            @Override
            public void onScanResult(int callbackType, ScanResult result) {
                Handler h = bleH;
                if (h != null) h.post(() -> handleScanResult(result));
            }

            @Override
            public void onScanFailed(final int errorCode) {
                Handler h = bleH;
                if (h == null) return;
                h.post(() -> {
                    bleScanning = false;
                    scanAddr = "";
                    proxState = "스캔 실패 (" + errorCode + ")";
                    diag("scan failed code=" + errorCode);
                    logic.resetToUnknown();
                    updateStatusLine("● 실행 중 · BLE 스캔 실패 (" + errorCode + ") — 다시 시도할게요");
                    if (Prefs.proxEnabled(ProximityService.this)) h.postDelayed(ProximityService.this::retryScan, WATCHDOG_INTERVAL_MS);
                });
            }
        };
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(0)
                .build();
        // Filter by the chosen device address: unfiltered scans are stopped by
        // Android when the screen goes off, so auto-lock would stop working.
        List<ScanFilter> filters = new ArrayList<>();
        filters.add(new ScanFilter.Builder().setDeviceAddress(wantAddr).build());
        try {
            scanner.startScan(filters, settings, scanCallback);
            bleScanning = true;
            scanAddr = wantAddr;
            firstSignalLogged = false;
            proxState = "스캔 중 (차 신호 없음)";
            refreshStatusNotification();
            logic.onScanStart(SystemClock.elapsedRealtime());
            scanStartedAt = SystemClock.elapsedRealtime();
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 스캔 시작 (" + wantAddr + ")");
        } catch (Exception e) {
            bleScanning = false;
            scanAddr = "";
            proxState = "스캔 권한 오류";
            updateStatusLine("● 실행 중 · 근접 자동화: BLE 스캔 권한 오류");
        }
    }

    private boolean firstSignalLogged = false;
    private long lastRssiLogAt = 0;

    private void retryScan() {
        if (bleH == null || !Prefs.proxEnabled(this)) return;
        if (bleScanning) return;
        refreshBle();
    }

    private void holdAwake(long ms) {
        try {
            if (wakeLock != null) wakeLock.acquire(ms);
        } catch (Exception ignored) {
        }
    }

    private void releaseAwake() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {
        }
    }

    private PendingIntent watchdogIntent() {
        Intent i = new Intent(this, ProximityService.class);
        i.setAction(ACTION_WATCHDOG);
        return PendingIntent.getForegroundService(this, 7003, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /**
     * While near the car, keep one wake-up alarm pending so a vanished signal is
     * noticed (and the car locked) even when the phone is asleep in a pocket.
     */
    private void armWakeAlarm() {
        if (!bleScanning || logic.state() != ProximityLogic.STATE_NEAR) return;
        long now = SystemClock.elapsedRealtime();
        if (wakeAlarmAt > now) return;
        long at = now + Prefs.proxLostSec(this) * 1000L + 2000L;
        try {
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am == null) return;
            am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, watchdogIntent());
            wakeAlarmAt = at;
        } catch (Exception ignored) {
        }
    }

    private void cancelWakeAlarm() {
        wakeAlarmAt = 0;
        try {
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null) am.cancel(watchdogIntent());
        } catch (Exception ignored) {
        }
    }

    private void stopBle() {
        cancelWakeAlarm();
        if (!bleScanning) {
            logic.onScanStopped();
            if (proxState.startsWith("스캔")) proxState = "스캔 중지";
            return;
        }
        try {
            if (scanner != null && scanCallback != null) scanner.stopScan(scanCallback);
        } catch (Exception ignored) {
        }
        bleScanning = false;
        scanAddr = "";
        scanCallback = null;
        proxState = Prefs.proxEnabled(this) ? "스캔 중지" : "꺼짐";
        diag("scan stopped");
        logic.onScanStopped();
    }

    private void handleScanResult(ScanResult result) {
        if (result == null) return;
        BluetoothDevice d = result.getDevice();
        if (d == null) return;
        String addr = Prefs.proxDeviceAddr(this);
        if (addr == null || addr.isEmpty() || !addr.equalsIgnoreCase(d.getAddress())) return;
        long nowMono = SystemClock.elapsedRealtime();
        int rssi = result.getRssi();
        lastRssi = rssi;
        lastRssiAtMs = System.currentTimeMillis();
        if (measuring()) {
            measureCount++;
            measureLastRssi = rssi;
            measureLastAtMs = lastRssiAtMs;
            DiagLog.log(this, "m", measureLabel + " " + rssi);
            logic.touch(nowMono);
            return;
        }
        if (rssi >= Prefs.proxOpenRssi(this)) heldLocks = 0;
        if (!firstSignalLogged) {
            firstSignalLogged = true;
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 첫 신호 " + rssi + " dBm");
        }
        if (nowMono - lastRssiLogAt >= 10000L) {
            lastRssiLogAt = nowMono;
            diag("rssi=" + rssi + " avg=" + logic.smoothedForLog() + " st=" + logic.state());
        }
        int action = logic.onRssi(rssi, nowMono,
                Prefs.proxOpenRssi(this), Prefs.proxLockRssi(this),
                Prefs.proxConfirmMs(this), Prefs.proxGraceSec(this) * 1000L,
                Prefs.proxSnoozeUntil(this) > System.currentTimeMillis());
        syncProxState();
        if (action == ProximityLogic.ACTION_UNLOCK) {
            lastUnlockAt = SystemClock.elapsedRealtime();
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 접근 감지 " + rssi + " dBm");
            onProximity(true, System.currentTimeMillis(), false);
        } else if (action == ProximityLogic.ACTION_LOCK) {
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 이탈 감지 " + rssi + " dBm");
            onProximity(false, System.currentTimeMillis(), false);
        }
        armWakeAlarm();
    }

    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            Handler h = bleH;
            if (h == null) return;
            watchdogCheck();
            h.postDelayed(this, WATCHDOG_INTERVAL_MS);
        }
    };

    /** Signal-loss check (BLE thread): run by the 5 s timer and by the wake alarm. */
    private void watchdogCheck() {
        try {
            if (measuring()) return;
            if (bleScanning && Prefs.proxEnabled(ProximityService.this)) {
                BluetoothManager bm = (BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
                BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
                boolean btOn = ad != null && ad.isEnabled();
                if (!btOn) {
                    // Bluetooth off / scan not reliable: never treat as leaving.
                    logic.resetToUnknown();
                } else {
                    int action = logic.onWatchdog(SystemClock.elapsedRealtime(),
                            Prefs.proxLostSec(ProximityService.this) * 1000L,
                            Prefs.proxGraceSec(ProximityService.this) * 1000L,
                            Prefs.proxSnoozeUntil(ProximityService.this) > System.currentTimeMillis());
                    if (action == ProximityLogic.ACTION_LOCK) {
                        onProximity(false, System.currentTimeMillis(), true);
                    } else if (action == ProximityLogic.ACTION_UNLOCK) {
                        lastUnlockAt = SystemClock.elapsedRealtime();
                        onProximity(true, System.currentTimeMillis(), false);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (bleScanning) syncProxState();
        armWakeAlarm();
    }

    /** Put the state machine's view into the notification text (BLE thread). */
    private void syncProxState() {
        int st = logic.state();
        boolean heard = lastRssiAtMs > 0 && System.currentTimeMillis() - lastRssiAtMs < 30000L;
        String now = st == ProximityLogic.STATE_NEAR ? "차 옆 (열림 처리됨)"
                : st == ProximityLogic.STATE_FAR ? "떨어져 있음 (다가오면 열림)"
                : heard ? "준비 중 (차에서 잠시 떨어지면 시작)" : "스캔 중 (차 신호 없음)";
        if (now.equals(proxState)) return;
        diag("state: " + proxState + " -> " + now + " rssi=" + lastRssi + " avg=" + logic.smoothedForLog());
        proxState = now;
        refreshStatusNotification();
    }

    private void cancelPendingAction() {
        Runnable r = pendingProx;
        pendingProx = null;
        Handler h = netH;
        if (r != null && h != null) h.removeCallbacks(r);
    }

    private void onProximity(final boolean approaching, final long eventAtMs, final boolean lostSignal) {
        Handler h = netH;
        if (h == null) return;
        final int gen = actionGen.get();
        final boolean dry = Prefs.proxDryRun(this);
        cancelPendingAction();
        // Keep the CPU awake until the command has been sent and its result read.
        holdAwake(WAKE_FOR_ACTION_MS);
        final Runnable[] self = new Runnable[1];
        self[0] = () -> {
            try {
                doProximityAction(approaching, gen, dry, eventAtMs, lostSignal, self[0]);
            } finally {
                if (pendingProx == self[0]) releaseAwake();
            }
        };
        pendingProx = self[0];
        // A status poll that is running must not hold the door command back.
        BydApi busy = api;
        if (busy != null) busy.skipPoll = true;
        h.post(self[0]);
    }

    /** Re-check right before sending that this event still matches the current settings. */
    private boolean stillValid(int gen, boolean eventDry) {
        if (gen != actionGen.get()) return false;
        if (!Prefs.proxEnabled(this)) return false;
        if (Prefs.proxDryRun(this) != eventDry) return false;
        if (!Prefs.hasAccount(this)) return false;
        return true;
    }

    /** LOCKDOOR, tried again when it could not be sent at all (no network while walking away). */
    private BydApi.CommandResult sendLock(int gen, boolean eventDry, long eventAtMs, Runnable self)
            throws Exception {
        for (int attempt = 0; ; attempt++) {
            try {
                return command("LOCKDOOR", null);
            } catch (IOException e) {
                if (attempt >= LOCK_RETRIES) throw e;
                Thread.sleep(LOCK_RETRY_DELAY_MS);
                long now = System.currentTimeMillis();
                // Give up when the settings changed, a newer event (e.g. coming back)
                // is waiting, auto-lock was paused, or the event is too old.
                if (!stillValid(gen, eventDry) || pendingProx != self
                        || Prefs.proxSnoozeUntil(this) > now
                        || now - eventAtMs > LOCK_MAX_AGE_MS) throw e;
                Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 재시도 (연결 실패)");
            }
        }
    }

    private void doProximityAction(boolean approaching, int gen, boolean eventDry,
                                   long eventAtMs, boolean lostSignal, Runnable self) {
        if (!stillValid(gen, eventDry)) {
            diag("proximity " + (approaching ? "unlock" : "lock") + " dropped: settings changed");
            return;
        }
        long startedAt = System.currentTimeMillis();
        diag("proximity " + (approaching ? "unlock" : "lock") + " begin waited="
                + (startedAt - eventAtMs) + "ms lostSignal=" + lostSignal + " dry=" + eventDry);
        if (startedAt - eventAtMs > (approaching ? UNLOCK_MAX_AGE_MS : LOCK_MAX_AGE_MS)) {
            Prefs.appendAction(this, timeStr(startedAt) + " 근접 자동 " + (approaching ? "잠금 해제" : "잠금")
                    + " 미실행 (이전 요청 지연)");
            if (!approaching) {
                notifyAlert("근접 자동 잠금을 보내지 못했어요",
                        "이전 요청이 오래 걸렸어요. 차 문 잠금을 확인해 주세요.", R.raw.snd_fail);
            } else {
                notifyAlert("근접 자동 잠금 해제를 보내지 못했어요",
                        "이전 요청이 오래 걸렸어요. 앱이나 알림의 버튼으로 직접 열어 주세요.", R.raw.snd_fail);
            }
            return;
        }
        // The user may have paused auto-lock while this event was waiting.
        if (!approaching && Prefs.proxSnoozeUntil(this) > startedAt) return;
        // A moving car has its driver in it: whatever the signal did, this is not
        // someone walking away or coming back (seen in the 2027-01-02 log).
        Map<String, Object> seen = recentStatus();
        double speed = seen == null ? Double.NaN : BydApi.dbl(seen.get("speed"));
        if (!Double.isNaN(speed) && speed > 1) {
            diag("proximity " + (approaching ? "unlock" : "lock") + " skipped: driving speed=" + speed);
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 주행 중이라 "
                    + (approaching ? "잠금 해제" : "잠금") + "를 보내지 않음");
            if (!approaching) logic.keepNearAfterRestart(SystemClock.elapsedRealtime());
            syncProxState();
            return;
        }
        // Calls/music are playing through the car: the driver is sitting in it.
        if (Prefs.proxHoldOnCarAudio(this) && carAudioState() == 1) {
            if (approaching) {
                diag("proximity unlock held: car audio connected");
                Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 차 오디오 연결 중이라 잠금 해제 보류");
                return;
            }
            if (lostSignal || ++heldLocks < HELD_LOCKS_MAX) {
                diag("proximity lock held: car audio connected, count=" + heldLocks + " lost=" + lostSignal);
                Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 차 오디오 연결 중이라 잠금 보류");
                logic.keepNearAfterRestart(SystemClock.elapsedRealtime());
                syncProxState();
                return;
            }
            diag("proximity lock: car audio still connected but the phone stayed away, locking");
        }
        if (!approaching) heldLocks = 0;
        if (eventDry) {
            long now = System.currentTimeMillis();
            String t = timeStr(now);
            String what = approaching
                    ? ("접근 감지 — 실제라면 문 잠금 해제" + (Prefs.proxAutoAirOn(this) ? " + 공조 켜기" : ""))
                    : ((lostSignal ? "신호 소실" : "이탈 감지") + " — 실제라면 문 잠금"
                    + (Prefs.proxAutoAirOff(this) ? " + 공조 끄기" : ""));
            notifyAlert("근접 시험 (알림만)", what + " (" + t + ") · 차량 조작 안 함");
            Prefs.appendAction(this, t + " 근접 시험: " + what + " (조작 안 함)");
            return;
        }
        try {
            if (approaching) {
                BydApi.CommandResult r = null;
                for (int n = 0; ; n++) {
                    BydApi.ApiException asleep = null;
                    try {
                        r = command("OPENDOOR", null);
                        diag("unlock result success=" + r.success + " unknown=" + r.unknown + " msg=" + r.message);
                        if (r.success || r.unknown) break;
                    } catch (BydApi.ApiException e) {
                        // 6002: the car did not wake up, so nothing was done. Worth another try.
                        diag("unlock error code=" + e.code + " try=" + n);
                        if (!"6002".equals(e.code)) throw e;
                        asleep = e;
                    }
                    // Not done: try again while the phone is still at the car.
                    boolean again = n < UNLOCK_FAIL_RETRIES;
                    if (again) {
                        holdAwake(WAKE_FOR_ACTION_MS);
                        Thread.sleep(UNLOCK_FAIL_RETRY_DELAY_MS);
                        again = stillValid(gen, eventDry) && pendingProx == self
                                && logic.state() == ProximityLogic.STATE_NEAR;
                    }
                    if (!again) {
                        if (asleep != null) throw asleep;
                        break;
                    }
                    Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접 자동 잠금 해제 재시도");
                }
                long now = System.currentTimeMillis();
                if (r.unknown) {
                    Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 해제 결과 미확인");
                    notifyAlert("근접 자동 잠금 해제 결과 미확인",
                            "명령은 보냈지만 결과를 확인하지 못했어요. 다시 보내지 않았어요 — 차 문 상태를 확인해 주세요.");
                    return;
                }
                if (!r.success) {
                    Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 해제 실패");
                    notifyAlert("근접 자동 잠금 해제 실패",
                            r.message == null ? "차량이 응답하지 않았어요" : r.message, R.raw.snd_fail);
                    return;
                }
                if (Prefs.proxAutoAirOn(this) && stillValid(gen, eventDry)) {
                    try {
                        command("OPENAIR", climateParams());
                    } catch (Exception ignored) {
                    }
                }
                Prefs.setLastUnlock(this, now);
                if (Prefs.proxBtReconnect(this)) {
                    // Only for a remote-started car (climate running); otherwise the car
                    // connects by itself once the driver gets in.
                    Map<String, Object> st = recentStatus();
                    long air = st == null ? 0 : BydApi.lng(st.get("airRunState"));
                    diag("bt reconnect: air=" + air);
                    Handler bh = bleH;
                    // Give the car a moment to connect by itself; only then step in.
                    if (air == 1 && bh != null) bh.postDelayed(this::cycleBluetoothForReconnect, BT_CHECK_DELAY_MS);
                }
                netH.removeCallbacks(statusTick);
                netH.postDelayed(statusTick, 4000L);
                Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 해제 완료 (감지 후 "
                        + Math.max(0, (now - eventAtMs) / 1000) + "초, 전송 대기 "
                        + Math.max(0, (startedAt - eventAtMs) / 1000) + "초)");
                showResult("근접 자동: 문 열림");
                if (Prefs.notifCmd(this)) {
                    notifyAlert("근접 자동", "문 잠금 해제 (" + timeStr(now) + ")", R.raw.snd_unlock);
                }
            } else {
                BydApi.CommandResult r = null;
                BydApi.ApiException lockErr = null;
                try {
                    r = sendLock(gen, eventDry, eventAtMs, self);
                    diag("lock result success=" + r.success + " unknown=" + r.unknown + " msg=" + r.message);
                } catch (BydApi.ApiException e) {
                    // The server refused or lost the request. Locking twice does no harm,
                    // so this is checked again and retried like an unconfirmed lock.
                    lockErr = e;
                    diag("lock error code=" + e.code);
                }
                for (int n = 0; n < LOCK_FAIL_RETRIES && (r == null || (!r.success && !r.unknown)); n++) {
                    // Not confirmed by the car (door still open, car busy): try again while
                    // the phone is still away and nothing newer is waiting.
                    holdAwake(WAKE_FOR_ACTION_MS);
                    Thread.sleep(LOCK_FAIL_RETRY_DELAY_MS);
                    if (!stillValid(gen, eventDry) || pendingProx != self
                            || Prefs.proxSnoozeUntil(this) > System.currentTimeMillis()
                            || logic.state() != ProximityLogic.STATE_FAR) break;
                    if (Prefs.proxHoldOnCarAudio(this) && carAudioState() == 1) {
                        diag("lock retry dropped: car audio connected");
                        break;
                    }
                    Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접 자동 잠금 재시도 ("
                            + (r == null ? "오류 " + lockErr.code : "차량 미확인") + ")");
                    try {
                        r = sendLock(gen, eventDry, System.currentTimeMillis(), self);
                        lockErr = null;
                        diag("lock retry result success=" + r.success + " unknown=" + r.unknown + " msg=" + r.message);
                    } catch (BydApi.ApiException e) {
                        r = null;
                        lockErr = e;
                        diag("lock retry error code=" + e.code);
                    }
                }
                if (r == null) throw lockErr;
                long now = System.currentTimeMillis();
                if (r.unknown) {
                    Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 결과 미확인"
                            + (lostSignal ? " (신호 소실)" : ""));
                    notifyAlert("근접 자동 잠금 결과 미확인",
                            "명령은 보냈지만 결과를 확인하지 못했어요. 다시 보내지 않았어요 — 잠금 상태를 확인해 주세요."
                                    + (lostSignal ? " 신호가 끊긴 상태였어요." : ""));
                    return;
                }
                if (!r.success) {
                    Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 실패"
                            + (lostSignal ? " (신호 소실)" : ""));
                    notifyAlert("근접 자동 잠금 실패",
                            (r.message == null ? "차량이 응답하지 않았어요" : r.message)
                                    + (lostSignal ? " — 신호가 끊긴 상태였어요. 잠금 상태를 확인해 주세요." : ""), R.raw.snd_fail);
                    return;
                }
                if (Prefs.proxAutoAirOff(this) && stillValid(gen, eventDry)) {
                    try {
                        command("CLOSEAIR", null);
                    } catch (Exception ignored) {
                    }
                }
                Prefs.setLastLock(this, now);
                netH.removeCallbacks(statusTick);
                netH.postDelayed(statusTick, 4000L);
                Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 완료" + (lostSignal ? " (신호 소실)" : ""));
                showResult("근접 자동: 문 잠김");
                if (lostSignal) {
                    // Signal vanished: the lock was sent, but ask the user to confirm.
                    notifyAlert("근접 자동 잠금",
                            "차 신호가 끊겨 잠금을 보냈어요 (" + timeStr(now) + "). 잠금 상태를 한 번 확인해 주세요.");
                } else if (Prefs.notifCmd(this)) {
                    notifyAlert("근접 자동", "문 잠금 (" + timeStr(now) + ")", R.raw.snd_lock);
                }
            }
        } catch (BydApi.ApiException e) {
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접 자동화 오류: " + e.code);
            showResult(approaching ? "근접 자동: 문 열기 실패" : "근접 자동: 잠금 실패");
            notifyAlert(approaching ? "근접 자동 잠금 해제 오류" : "근접 자동 잠금을 보내지 못했어요",
                    BydApi.describeError(e) + (approaching ? "" : " — 차 문 잠금을 확인해 주세요."), R.raw.snd_fail);
        } catch (Exception e) {
            String why = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접 자동 "
                    + (approaching ? "잠금 해제" : "잠금") + " 전송 실패: " + why);
            notifyAlert(approaching ? "근접 자동 잠금 해제를 보내지 못했어요" : "근접 자동 잠금을 보내지 못했어요",
                    why + (approaching ? "" : " — 차 문 잠금을 확인해 주세요."), R.raw.snd_fail);
        }
    }
}
