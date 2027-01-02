package com.gmkim.sealionremote;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Saved BYD account (password + PIN encrypted with Android Keystore) and app settings. */
final class Prefs {
    private static final String FILE = "sealionremote";
    private static final String KEY_EMAIL = "email";
    private static final String KEY_PW = "pw";
    private static final String KEY_PIN = "pin";
    private static final String KEY_AUTO_REFRESH = "auto_refresh";
    private static final String KEY_TEMP = "climate_temp";
    private static final String KEY_DUR = "climate_dur";
    private static final String KEY_CYCLE = "climate_cycle";
    private static final String KEY_CONFIRM = "confirm_actions";
    private static final String KEY_COUNTRY = "country";
    private static final String KEY_LOG = "action_log";
    private static final String KEY_LAST_LOCK = "last_lock";
    private static final String KEY_LAST_UNLOCK = "last_unlock";
    private static final String KEY_LOCK_CLOSE_WIN = "lock_close_win";
    private static final String KEY_LOCK_CLOSE_TRUNK = "lock_close_trunk";
    private static final String KEY_LOW_BATT = "low_batt_threshold";
    private static final String KEY_PROX_ENABLED = "prox_enabled";
    private static final String KEY_PROX_NAME = "prox_name";
    private static final String KEY_PROX_ADDR = "prox_addr";
    private static final String KEY_PROX_OPEN_RSSI = "prox_open_rssi_v2";
    private static final String KEY_PROX_LOCK_RSSI = "prox_lock_rssi_v2";
    private static final String KEY_PROX_GRACE_SEC = "prox_grace_sec";
    private static final String KEY_PROX_CONFIRM_MS = "prox_confirm_ms";
    private static final String KEY_PROX_SNOOZE_UNTIL = "prox_snooze_until";
    private static final String KEY_PROX_AIR_ON = "prox_air_on";
    private static final String KEY_PROX_AIR_OFF = "prox_air_off";
    private static final String KEY_PROX_DRY = "prox_dry_run";
    private static final String KEY_NOTIF_BG = "notif_bg";
    private static final String KEY_NOTIF_ALERTS = "notif_alerts";
    private static final String KEY_NOTIF_CMD = "notif_cmd";
    private static final String KEY_NOTIF_SOUND = "notif_sound";
    private static final String KEY_ALERT_BATT_ON = "alert_batt_on";
    private static final String KEY_ALERT_DOOR_ON = "alert_door_on";
    private static final String KEY_PROX_LOST_SEC = "prox_lost_sec";
    private static final String KEY_SIMPLE_MODE = "simple_mode";
    private static final String KEY_SOUND_VOLUME = "sound_volume";
    private static final String KEY_SELECTED_VIN = "selected_vin";
    private static final String KEY_PIN_FAIL_COUNT = "pin_fail_count";
    private static final String KEY_PIN_FAIL_FIRST = "pin_fail_first";
    private static final String KEY_PIN_BLOCK_UNTIL = "pin_block_until";
    private static final String KEY_TILE_LAYOUT = "tile_layout";
    private static final String KEY_MACRO_PREFIX = "macro_";

    /** Dashboard tile layout: 3 columns x 5 rows = 15 slots; "" means empty slot. */
    static final String[] DEFAULT_TILES = {
            "depart", "finish", "closelock",
            "lock", "unlock", "hazard",
            "air_on", "air_off", "find",
            "win_close", "trunk_open", "trunk_close",
            "seat_driver", "seat_pass", "wheel"
    };

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    // ---- account ----

    static String email(Context c) {
        return sp(c).getString(KEY_EMAIL, "");
    }

    static String password(Context c) {
        return SecureStore.decrypt(c, sp(c).getString(KEY_PW, ""));
    }

    static String pin(Context c) {
        return SecureStore.decrypt(c, sp(c).getString(KEY_PIN, ""));
    }

    static boolean hasAccount(Context c) {
        return !email(c).isEmpty() && !password(c).isEmpty();
    }

    /**
     * Save the account only when both secrets could be encrypted. On failure
     * nothing is written, so an empty password/PIN is never stored.
     */
    static boolean save(Context c, String email, String password, String pin) {
        String pwEnc = SecureStore.encrypt(c, password);
        String pinEnc = SecureStore.encrypt(c, pin);
        if (pwEnc == null || pinEnc == null || pwEnc.isEmpty() || pinEnc.isEmpty()) return false;
        sp(c).edit()
                .putString(KEY_EMAIL, email)
                .putString(KEY_PW, pwEnc)
                .putString(KEY_PIN, pinEnc)
                .apply();
        return true;
    }

    static String selectedVin(Context c) {
        return sp(c).getString(KEY_SELECTED_VIN, "");
    }

    static void setSelectedVin(Context c, String vin) {
        sp(c).edit().putString(KEY_SELECTED_VIN, vin == null ? "" : vin).apply();
    }

    // ---- control PIN failure guard (avoid burning attempts / locking the account) ----

    static boolean pinBlocked(Context c) {
        return sp(c).getLong(KEY_PIN_BLOCK_UNTIL, 0) > System.currentTimeMillis();
    }

    static long pinBlockMinutes(Context c) {
        long ms = sp(c).getLong(KEY_PIN_BLOCK_UNTIL, 0) - System.currentTimeMillis();
        return Math.max(1L, (ms + 59999L) / 60000L);
    }

    static void recordPinFailure(Context c) {
        long now = System.currentTimeMillis();
        long first = sp(c).getLong(KEY_PIN_FAIL_FIRST, 0);
        int count = (first > 0 && now - first < 24L * 3600L * 1000L)
                ? sp(c).getInt(KEY_PIN_FAIL_COUNT, 0) + 1 : 1;
        if (count == 1) first = now;
        SharedPreferences.Editor e = sp(c).edit()
                .putInt(KEY_PIN_FAIL_COUNT, count)
                .putLong(KEY_PIN_FAIL_FIRST, first);
        if (count >= 3) e.putLong(KEY_PIN_BLOCK_UNTIL, now + 10L * 60L * 1000L);
        e.apply();
    }

    static void blockPinFor(Context c, long ms) {
        sp(c).edit().putLong(KEY_PIN_BLOCK_UNTIL, System.currentTimeMillis() + ms).apply();
    }

    static void clearPinFailures(Context c) {
        sp(c).edit()
                .remove(KEY_PIN_FAIL_COUNT)
                .remove(KEY_PIN_FAIL_FIRST)
                .remove(KEY_PIN_BLOCK_UNTIL)
                .apply();
    }

    static void clearAccount(Context c) {
        sp(c).edit().remove(KEY_EMAIL).remove(KEY_PW).remove(KEY_PIN).apply();
    }

    static List<String> tileLayout(Context c) {
        String raw = sp(c).getString(KEY_TILE_LAYOUT, "");
        List<String> out = new ArrayList<>();
        if (raw.isEmpty()) {
            out.addAll(Arrays.asList(DEFAULT_TILES));
            return out;
        }
        String[] parts = raw.split("\\|", -1);
        for (int i = 0; i < DEFAULT_TILES.length; i++) {
            out.add(i < parts.length ? parts[i] : "");
        }
        // v0.8.3 default had the (frequently unsupported) window-vent tile; upgrade it.
        if ("win_open".equals(out.get(9)) && "depart".equals(out.get(0)) && "finish".equals(out.get(1))) {
            List<String> upgraded = new ArrayList<>(Arrays.asList(DEFAULT_TILES));
            if (out.size() == upgraded.size()) {
                boolean sameAsOld = true;
                for (int i = 0; i < out.size(); i++) {
                    if (i == 9) continue;
                    if (!out.get(i).equals(upgraded.get(i))) { sameAsOld = false; break; }
                }
                if (sameAsOld) {
                    setTileLayout(c, upgraded);
                    return upgraded;
                }
            }
        }
        return out;
    }

    static void setTileLayout(Context c, List<String> tiles) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DEFAULT_TILES.length; i++) {
            if (i > 0) sb.append('|');
            if (i < tiles.size() && tiles.get(i) != null) sb.append(tiles.get(i));
        }
        sp(c).edit().putString(KEY_TILE_LAYOUT, sb.toString()).apply();
    }

    static void resetTileLayout(Context c) {
        sp(c).edit().remove(KEY_TILE_LAYOUT).apply();
    }

    /** Multi-function buttons (macro tiles) and their selectable actions. */
    static final String[] MACRO_IDS = {"depart", "finish", "closelock", "closeall"};

    static String macroDefaultActions(String macroId) {
        switch (macroId) {
            case "depart": return "unlock,air_on";
            case "finish": return "win_close,air_off,lock";
            case "closelock": return "win_close,trunk_close,lock";
            case "closeall": return "win_close,trunk_close";
            default: return "";
        }
    }

    static List<String> macroActions(Context c, String macroId) {
        // null = never edited (use defaults); "" = the user removed every action.
        String raw = sp(c).getString(KEY_MACRO_PREFIX + macroId, null);
        if (raw == null) raw = macroDefaultActions(macroId);
        List<String> out = new ArrayList<>();
        if (raw.trim().isEmpty()) return out;
        for (String part : raw.split(",")) {
            String p = part.trim();
            if (!p.isEmpty()) out.add(p);
        }
        return out;
    }

    static void setMacroActions(Context c, String macroId, List<String> actions) {
        StringBuilder sb = new StringBuilder();
        for (String a : actions) {
            if (a == null || a.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(a.trim());
        }
        sp(c).edit().putString(KEY_MACRO_PREFIX + macroId, sb.toString()).apply();
    }

    static void resetMacroActions(Context c) {
        android.content.SharedPreferences.Editor e = sp(c).edit();
        for (String id : MACRO_IDS) e.remove(KEY_MACRO_PREFIX + id);
        e.apply();
    }

    // ---- settings ----

    /** Auto status refresh interval in seconds; 0 = off. */
    static int autoRefresh(Context c) {
        return sp(c).getInt(KEY_AUTO_REFRESH, 0);
    }

    static void setAutoRefresh(Context c, int sec) {
        sp(c).edit().putInt(KEY_AUTO_REFRESH, sec).apply();
    }

    static int climateTemp(Context c) {
        return sp(c).getInt(KEY_TEMP, 22);
    }

    static void setClimateTemp(Context c, int temp) {
        sp(c).edit().putInt(KEY_TEMP, temp).apply();
    }

    /** Climate run duration code: 1=10min, 2=15, 3=20, 4=25, 5=30. */
    static int climateDuration(Context c) {
        int v = sp(c).getInt(KEY_DUR, 3);
        if (v < 1 || v > 5) v = 3;
        return v;
    }

    static void setClimateDuration(Context c, int code) {
        sp(c).edit().putInt(KEY_DUR, code).apply();
    }

    /** 2 = recirculate (internal), 1 = fresh (external). */
    static int climateCycle(Context c) {
        int v = sp(c).getInt(KEY_CYCLE, 2);
        return v == 1 ? 1 : 2;
    }

    static void setClimateCycle(Context c, int mode) {
        sp(c).edit().putInt(KEY_CYCLE, mode).apply();
    }

    /** Button/alert sound volume percent (10..100, default 40). */
    static int soundVolume(Context c) {
        int v = sp(c).getInt(KEY_SOUND_VOLUME, 40);
        if (v < 5) v = 5;
        if (v > 100) v = 100;
        return v;
    }

    static void setSoundVolume(Context c, int v) {
        if (v < 5) v = 5;
        if (v > 100) v = 100;
        sp(c).edit().putInt(KEY_SOUND_VOLUME, v).apply();
    }

    static final int MODE_STANDARD = 0;
    static final int MODE_SIMPLE = 1;
    static final int MODE_HYUNDAI = 2;

    static int uiMode(Context c) {
        int m = sp(c).getInt("ui_mode", -1);
        if (m < 0) return sp(c).getBoolean(KEY_SIMPLE_MODE, false) ? MODE_SIMPLE : MODE_STANDARD;
        return m;
    }

    static void setUiMode(Context c, int mode) {
        sp(c).edit().putInt("ui_mode", mode).putBoolean(KEY_SIMPLE_MODE, mode == MODE_SIMPLE).apply();
    }

    static String uiModeName(Context c) {
        int m = uiMode(c);
        return m == MODE_SIMPLE ? "심플" : (m == MODE_HYUNDAI ? "현기" : "표준");
    }

    static boolean simpleMode(Context c) { return uiMode(c) == MODE_SIMPLE; }
    static void setSimpleMode(Context c, boolean on) { setUiMode(c, on ? MODE_SIMPLE : MODE_STANDARD); }

    static boolean confirmActions(Context c) {
        return sp(c).getBoolean(KEY_CONFIRM, false);
    }

    static void setConfirmActions(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_CONFIRM, on).apply();
    }

    /** Country preset key: KR, EU, AU, SA, UZ, NO. */
    static String country(Context c) {
        String v = sp(c).getString(KEY_COUNTRY, "KR");
        return v == null || v.isEmpty() ? "KR" : v;
    }

    static void setCountry(Context c, String key) {
        sp(c).edit().putString(KEY_COUNTRY, key).apply();
    }

    // ---- action log & timestamps ----

    static String actionLog(Context c) {
        return sp(c).getString(KEY_LOG, "");
    }

    static void appendAction(Context c, String line) {
        DiagLog.log(c, "act", line);
        String cur = actionLog(c);
        String[] parts = cur.isEmpty() ? new String[0] : cur.split("\n");
        StringBuilder sb = new StringBuilder();
        int start = Math.max(0, parts.length - 8);
        for (int i = start; i < parts.length; i++) {
            if (parts[i].trim().isEmpty()) continue;
            sb.append(parts[i]).append('\n');
        }
        sb.append(line);
        sp(c).edit().putString(KEY_LOG, sb.toString()).apply();
    }

    static void clearLog(Context c) {
        sp(c).edit().remove(KEY_LOG).apply();
    }

    static long lastLock(Context c) {
        return sp(c).getLong(KEY_LAST_LOCK, 0);
    }

    static void setLastLock(Context c, long ms) {
        sp(c).edit().putLong(KEY_LAST_LOCK, ms).apply();
    }

    /** When locking: close windows first. */
    static boolean lockCloseWindows(Context c) {
        return sp(c).getBoolean(KEY_LOCK_CLOSE_WIN, false);
    }

    static void setLockCloseWindows(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_LOCK_CLOSE_WIN, on).apply();
    }

    /** When locking: close the trunk first. */
    static boolean lockCloseTrunk(Context c) {
        return sp(c).getBoolean(KEY_LOCK_CLOSE_TRUNK, false);
    }

    static void setLockCloseTrunk(Context c, boolean on) {
        sp(c).edit().putBoolean(KEY_LOCK_CLOSE_TRUNK, on).apply();
    }

    /** Low battery warning threshold in %; 0 = off. */
    static int lowBatteryThreshold(Context c) {
        return sp(c).getInt(KEY_LOW_BATT, 20);
    }

    static void setLowBatteryThreshold(Context c, int pct) {
        sp(c).edit().putInt(KEY_LOW_BATT, pct).apply();
    }

    // ---- proximity automation / notifications ----

    static boolean proxEnabled(Context c) { return sp(c).getBoolean(KEY_PROX_ENABLED, false); }
    static void setProxEnabled(Context c, boolean on) { sp(c).edit().putBoolean(KEY_PROX_ENABLED, on).apply(); }

    static String proxDeviceName(Context c) { return sp(c).getString(KEY_PROX_NAME, ""); }
    static String proxDeviceAddr(Context c) { return sp(c).getString(KEY_PROX_ADDR, ""); }

    static void setProxDevice(Context c, String name, String addr) {
        sp(c).edit().putString(KEY_PROX_NAME, name).putString(KEY_PROX_ADDR, addr).apply();
    }

    /** The car's phone-audio (calls/music) Bluetooth device; empty = any connected device named BYD. */
    static String carAudioAddr(Context c) { return sp(c).getString("car_audio_addr", ""); }
    static String carAudioName(Context c) { return sp(c).getString("car_audio_name", ""); }
    static void setCarAudio(Context c, String name, String addr) {
        sp(c).edit().putString("car_audio_name", name).putString("car_audio_addr", addr).apply();
    }
    /** While the phone plays through the car, the driver is in it: hold automatic lock/unlock. */
    static boolean proxHoldOnCarAudio(Context c) { return sp(c).getBoolean("prox_hold_car_audio", true); }
    static void setProxHoldOnCarAudio(Context c, boolean on) { sp(c).edit().putBoolean("prox_hold_car_audio", on).apply(); }

    static int proxOpenRssi(Context c) { return sp(c).getInt(KEY_PROX_OPEN_RSSI, -62); }

    /** Minimum gap between approach (unlock) and departure (lock) thresholds. */
    static final int RSSI_MIN_GAP = 6;

    static boolean rssiConfigValid(Context c) {
        return proxOpenRssi(c) - proxLockRssi(c) >= RSSI_MIN_GAP;
    }

    static boolean setProxOpenRssi(Context c, int v) {
        if (v - proxLockRssi(c) < RSSI_MIN_GAP) return false;
        sp(c).edit().putInt(KEY_PROX_OPEN_RSSI, v).apply();
        return true;
    }

    static int proxLockRssi(Context c) { return sp(c).getInt(KEY_PROX_LOCK_RSSI, -75); }

    static boolean setProxLockRssi(Context c, int v) {
        if (proxOpenRssi(c) - v < RSSI_MIN_GAP) return false;
        sp(c).edit().putInt(KEY_PROX_LOCK_RSSI, v).apply();
        return true;
    }

    /** Seconds without any BLE advertisement before it is treated as leaving. */
    static int proxLostSec(Context c) {
        int v = sp(c).getInt(KEY_PROX_LOST_SEC, 25);
        return v < 5 ? 25 : v;
    }

    static void setProxLostSec(Context c, int v) { sp(c).edit().putInt(KEY_PROX_LOST_SEC, v).apply(); }

    static int proxGraceSec(Context c) { return sp(c).getInt(KEY_PROX_GRACE_SEC, 10); }
    static void setProxGraceSec(Context c, int v) { sp(c).edit().putInt(KEY_PROX_GRACE_SEC, v).apply(); }

    static int proxConfirmMs(Context c) { return sp(c).getInt(KEY_PROX_CONFIRM_MS, 1000); }
    static void setProxConfirmMs(Context c, int v) { sp(c).edit().putInt(KEY_PROX_CONFIRM_MS, v).apply(); }

    static long proxSnoozeUntil(Context c) { return sp(c).getLong(KEY_PROX_SNOOZE_UNTIL, 0); }
    static void setProxSnoozeUntil(Context c, long untilMs) { sp(c).edit().putLong(KEY_PROX_SNOOZE_UNTIL, untilMs).apply(); }

    static boolean proxAutoAirOn(Context c) { return sp(c).getBoolean(KEY_PROX_AIR_ON, false); }
    static void setProxAutoAirOn(Context c, boolean on) { sp(c).edit().putBoolean(KEY_PROX_AIR_ON, on).apply(); }

    static boolean proxAutoAirOff(Context c) { return sp(c).getBoolean(KEY_PROX_AIR_OFF, false); }
    static void setProxAutoAirOff(Context c, boolean on) { sp(c).edit().putBoolean(KEY_PROX_AIR_OFF, on).apply(); }

    /** Experimental: after an automatic unlock of a remote-started car, cycle Bluetooth so the phone reconnects. */
    static boolean proxBtReconnect(Context c) { return sp(c).getBoolean("prox_bt_reconnect", true); }
    static void setProxBtReconnect(Context c, boolean on) { sp(c).edit().putBoolean("prox_bt_reconnect", on).apply(); }

    /** Dry run: notify what proximity would do, without sending any car command. */
    static boolean proxDryRun(Context c) { return sp(c).getBoolean(KEY_PROX_DRY, false); }
    static void setProxDryRun(Context c, boolean on) { sp(c).edit().putBoolean(KEY_PROX_DRY, on).apply(); }

    static boolean notifBg(Context c) { return sp(c).getBoolean(KEY_NOTIF_BG, false); }
    static void setNotifBg(Context c, boolean on) { sp(c).edit().putBoolean(KEY_NOTIF_BG, on).apply(); }

    static boolean notifAlerts(Context c) { return sp(c).getBoolean(KEY_NOTIF_ALERTS, true); }
    static void setNotifAlerts(Context c, boolean on) { sp(c).edit().putBoolean(KEY_NOTIF_ALERTS, on).apply(); }

    static boolean notifCmd(Context c) { return sp(c).getBoolean(KEY_NOTIF_CMD, true); }
    static void setNotifCmd(Context c, boolean on) { sp(c).edit().putBoolean(KEY_NOTIF_CMD, on).apply(); }

    static boolean notifSound(Context c) { return sp(c).getBoolean(KEY_NOTIF_SOUND, true); }
    static void setNotifSound(Context c, boolean on) { sp(c).edit().putBoolean(KEY_NOTIF_SOUND, on).apply(); }

    static boolean alertBatteryOn(Context c) { return sp(c).getBoolean(KEY_ALERT_BATT_ON, false); }
    static void setAlertBatteryOn(Context c, boolean on) { sp(c).edit().putBoolean(KEY_ALERT_BATT_ON, on).apply(); }

    static boolean alertDoorOpenOn(Context c) { return sp(c).getBoolean(KEY_ALERT_DOOR_ON, false); }
    static void setAlertDoorOpenOn(Context c, boolean on) { sp(c).edit().putBoolean(KEY_ALERT_DOOR_ON, on).apply(); }

    static long lastUnlock(Context c) {
        return sp(c).getLong(KEY_LAST_UNLOCK, 0);
    }

    static void setLastUnlock(Context c, long ms) {
        sp(c).edit().putLong(KEY_LAST_UNLOCK, ms).apply();
    }
}
