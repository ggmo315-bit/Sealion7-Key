package com.gmkim.sealionremote;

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
import android.os.SystemClock;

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

    /** True while the foreground service is running (shown in the app UI). */
    public static volatile boolean running = false;

    // Live diagnostics for the settings screen.
    public static volatile String proxState = "꺼짐";
    public static volatile int lastRssi = 0;
    public static volatile long lastRssiAtMs = 0;
    public static volatile int alertCount = 0;
    public static volatile String lastAlertText = "";

    /** Live instance, used only to invalidate an in-flight session on logout/demo. */
    private static volatile ProximityService instance;

    /** A queued proximity action older than this is never sent. */
    private static final long EVENT_MAX_AGE_MS = 15000L;
    private static final long WATCHDOG_INTERVAL_MS = 5000L;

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
            Handler h = bleH;
            if (h == null) return;
            h.post(() -> {
                if (st == BluetoothAdapter.STATE_ON) {
                    bleScanning = false;
                    refreshBle();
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
        Notifier.ensureChannels(this);
        bleThread = new HandlerThread("sealion-ble");
        bleThread.start();
        bleH = new Handler(bleThread.getLooper());
        netThread = new HandlerThread("sealion-net");
        netThread.start();
        netH = new Handler(netThread.getLooper());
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
        if (ACTION_CLEAR_ALERTS.equals(action)) {
            alertCount = 0;
            lastAlertText = "";
            refreshStatusNotification();
            return START_STICKY;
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
        if (bleH != null) bleH.post(this::refreshBle);
        else refreshBle();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        instance = null;
        proxState = "꺼짐";
        alertCount = 0;
        lastAlertText = "";
        actionGen.incrementAndGet();
        cancelPendingAction();
        stopBle();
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

    private void updateStatusLine(String line) {
        statusLine = line.startsWith("●") ? line : "● 실행 중 · " + line;
        refreshStatusNotification();
    }

    private String notificationText() {
        String base = statusLine;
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
            Notifier.playSound(c, soundRes);
        } else {
            Notifier.alertWithSound(c, Notifier.ID_CMD, "씨라이언7 리모컨", text, soundRes);
        }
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


    private static int seatCmdValue(Object state) {
        long v = BydApi.lng(state);
        if (v == 3) return 1;
        if (v == 2) return 2;
        if (v == 1) return 3;
        return 0;
    }

    /** Full VENTILATIONHEATING payload: turns on steering wheel heat while keeping current seat heat/vent. */
    private Map<String, Object> steeringWheelParams() throws Exception {
        ensureSession();
        Map<String, Object> rt = null;
        try {
            rt = api.realtime(vin, energyType);
        } catch (Exception ignored) {
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("chairType", "5");
        p.put("remoteMode", 1);
        p.put("mainHeat", seatCmdValue(rt == null ? null : rt.get("mainSeatHeatState")));
        p.put("mainVentilation", seatCmdValue(rt == null ? null : rt.get("mainSeatVentilationState")));
        p.put("copilotHeat", seatCmdValue(rt == null ? null : rt.get("copilotSeatHeatState")));
        p.put("copilotVentilation", seatCmdValue(rt == null ? null : rt.get("copilotSeatVentilationState")));
        p.put("lrSeatHeatState", seatCmdValue(rt == null ? null : rt.get("lrSeatHeatState")));
        p.put("lrSeatVentilationState", seatCmdValue(rt == null ? null : rt.get("lrSeatVentilationState")));
        p.put("lrThirdHeatState", 0);
        p.put("lrThirdVentilationState", 0);
        p.put("rrSeatHeatState", seatCmdValue(rt == null ? null : rt.get("rrSeatHeatState")));
        p.put("rrSeatVentilationState", seatCmdValue(rt == null ? null : rt.get("rrSeatVentilationState")));
        p.put("rrThirdHeatState", 0);
        p.put("rrThirdVentilationState", 0);
        p.put("steeringWheelHeatState", 1);
        return p;
    }

    /**
     * Send one command. There is deliberately no automatic re-send here: a
     * session error raised while polling must not duplicate a command that may
     * already have reached the car.
     */
    private BydApi.CommandResult command(String type, Map<String, Object> params) throws Exception {
        ensureSession();
        if (!api.commandsEnabled()) api.verifyControlPassword(vin, pinHash);
        return api.command(vin, type, params, pinHash);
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
        if (!Prefs.hasAccount(this)) {
            stopSelf();
            return;
        }
        try {
            ensureSession();
            Map<String, Object> rt = api.realtime(vin, energyType);
            updateStatusLine("● 실행 중 · " + formatLine(rt));
            if (Prefs.notifAlerts(this)) evaluateAlerts(rt);
        } catch (Exception e) {
            if (!Prefs.hasAccount(this)) {
                stopSelf();
                return;
            }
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
        if (Prefs.proxEnabled(this)) sb.append(Prefs.proxDryRun(this) ? "근접 시험(알림만) · " : "근접 자동화 켜짐 · ");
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

    private void startBle() {
        String addr = Prefs.proxDeviceAddr(this);
        if (addr == null || addr.isEmpty()) {
            proxState = "기기 선택 필요";
            updateStatusLine("● 실행 중 · 근접 자동화: 블루투스 기기 선택 필요");
            return;
        }
        if (bleScanning && addr.equalsIgnoreCase(scanAddr)) return;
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
            proxState = "스캔 중 (신호 대기)";
            logic.onScanStart(SystemClock.elapsedRealtime());
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 스캔 시작 (" + wantAddr + ")");
        } catch (Exception e) {
            bleScanning = false;
            scanAddr = "";
            proxState = "스캔 권한 오류";
            updateStatusLine("● 실행 중 · 근접 자동화: BLE 스캔 권한 오류");
        }
    }

    private boolean firstSignalLogged = false;

    private void retryScan() {
        if (bleH == null || !Prefs.proxEnabled(this)) return;
        if (bleScanning) return;
        refreshBle();
    }

    private void stopBle() {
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
        if (!firstSignalLogged) {
            firstSignalLogged = true;
            Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접: 첫 신호 " + rssi + " dBm");
        }
        int action = logic.onRssi(rssi, nowMono,
                Prefs.proxOpenRssi(this), Prefs.proxLockRssi(this),
                Prefs.proxConfirmMs(this), Prefs.proxGraceSec(this) * 1000L,
                Prefs.proxSnoozeUntil(this) > System.currentTimeMillis());
        proxState = logic.state() == ProximityLogic.STATE_NEAR ? "근접 (차 옆)"
                : (logic.state() == ProximityLogic.STATE_FAR ? "이탈" : "대기 (미확인)");
        if (action == ProximityLogic.ACTION_UNLOCK) {
            lastUnlockAt = SystemClock.elapsedRealtime();
            onProximity(true, System.currentTimeMillis(), false);
        } else if (action == ProximityLogic.ACTION_LOCK) {
            onProximity(false, System.currentTimeMillis(), false);
        }
    }

    private final Runnable watchdog = new Runnable() {
        @Override
        public void run() {
            Handler h = bleH;
            if (h == null) return;
            try {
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
            h.postDelayed(this, WATCHDOG_INTERVAL_MS);
        }
    };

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
        Runnable r = () -> doProximityAction(approaching, gen, dry, eventAtMs, lostSignal);
        pendingProx = r;
        h.post(r);
    }

    /** Re-check right before sending that this event still matches the current settings. */
    private boolean stillValid(int gen, boolean eventDry, long eventAtMs) {
        if (gen != actionGen.get()) return false;
        if (!Prefs.proxEnabled(this)) return false;
        if (Prefs.proxDryRun(this) != eventDry) return false;
        if (!Prefs.hasAccount(this)) return false;
        if (System.currentTimeMillis() - eventAtMs > EVENT_MAX_AGE_MS) return false;
        return true;
    }

    private void doProximityAction(boolean approaching, int gen, boolean eventDry,
                                   long eventAtMs, boolean lostSignal) {
        if (!stillValid(gen, eventDry, eventAtMs)) return;
        if (eventDry) {
            long now = System.currentTimeMillis();
            String t = timeStr(now);
            String what = approaching
                    ? ("접근 감지 — 실제라면 문 잠금 해제" + (Prefs.proxAutoAirOn(this) ? " + 공조 켜기" : "")
                    + (Prefs.proxAutoWheelOn(this) ? " + 핸들 열선 켜기" : ""))
                    : ((lostSignal ? "신호 소실" : "이탈 감지") + " — 실제라면 문 잠금"
                    + (Prefs.proxAutoAirOff(this) ? " + 공조 끄기" : ""));
            notifyAlert("근접 시험 (알림만)", what + " (" + t + ") · 차량 조작 안 함");
            Prefs.appendAction(this, t + " 근접 시험: " + what + " (조작 안 함)");
            return;
        }
        try {
            if (approaching) {
                BydApi.CommandResult r = command("OPENDOOR", null);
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
                if (Prefs.proxAutoAirOn(this) && stillValid(gen, eventDry, eventAtMs)) {
                    try {
                        command("OPENAIR", climateParams());
                    } catch (Exception ignored) {
                    }
                }
                if (Prefs.proxAutoWheelOn(this) && stillValid(gen, eventDry, eventAtMs)) {
                    try {
                        command("VENTILATIONHEATING", steeringWheelParams());
                        Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접 자동 핸들 열선 켜기 완료");
                    } catch (Exception ignored) {
                        Prefs.appendAction(this, timeStr(System.currentTimeMillis()) + " 근접 자동 핸들 열선 켜기 실패");
                    }
                }
                Prefs.setLastUnlock(this, now);
                Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 해제 완료");
                if (Prefs.notifCmd(this)) {
                    notifyAlert("근접 자동", "문 잠금 해제 (" + timeStr(now) + ")", R.raw.snd_unlock);
                }
            } else {
                BydApi.CommandResult r = command("LOCKDOOR", null);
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
                if (Prefs.proxAutoAirOff(this) && stillValid(gen, eventDry, eventAtMs)) {
                    try {
                        command("CLOSEAIR", null);
                    } catch (Exception ignored) {
                    }
                }
                Prefs.setLastLock(this, now);
                Prefs.appendAction(this, timeStr(now) + " 근접 자동 잠금 완료" + (lostSignal ? " (신호 소실)" : ""));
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
            notifyAlert("근접 자동화 오류", e.code + " " + e.getMessage());
        } catch (Exception e) {
            notifyAlert("근접 자동화 오류",
                    e.getMessage() == null ? "알 수 없는 오류" : e.getMessage());
        }
    }
}
