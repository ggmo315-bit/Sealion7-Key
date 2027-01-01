package com.gmkim.sealionremote;

/**
 * Pure state machine for BLE proximity automation (approach → unlock, leave → lock).
 *
 * Safety rules (from the v0.7.0 review):
 * - Starts in {@link #STATE_UNKNOWN}; it only unlocks after the car was confirmed far,
 *   so restarting the service while standing next to the car never opens it.
 * - Silence (watchdog) while near counts as leaving and locks the car; silence while
 *   unknown just arms the "far" state. Bluetooth being off is handled by the caller
 *   resetting to unknown, never as a departure.
 * - A short cooldown after an automatic lock prevents lock/unlock flapping.
 *
 * Methods are synchronized: the service resets it from the main thread while BLE
 * results arrive on the scan thread.
 */
final class ProximityLogic {

    static final int STATE_UNKNOWN = 0;
    static final int STATE_NEAR = 1;
    static final int STATE_FAR = 2;

    static final int ACTION_NONE = 0;
    static final int ACTION_UNLOCK = 1;
    static final int ACTION_LOCK = 2;

    static final long UNLOCK_COOLDOWN_MS = 30000L;
    /**
     * While unknown, a signal that stays below the open threshold this long also
     * confirms "not next to the car" (otherwise a phone that never leaves the car's
     * radio range after a restart would never unlock).
     */
    static final long UNKNOWN_ARM_MS = 20000L;
    /**
     * Leaving is judged on the median of this many seconds of packets. Measured in the
     * car (2027-01-01): single packets swing by 30 dB even when the phone does not move,
     * while the 10 s median sits near -68 on the driver's seat and -77 some 25 s walk away.
     */
    static final long WINDOW_MS = 10000L;
    private static final int LEAVE_MIN_PACKETS = 5;
    private static final long LEAVE_MIN_SPAN_MS = 6000L;
    /** Approaching is judged on the median of the last few packets, so it reacts in 2-3 s. */
    private static final int APPROACH_PACKETS = 3;
    private static final long APPROACH_MAX_AGE_MS = 5000L;

    private final long[] bufT = new long[256];
    private final int[] bufR = new int[256];
    private int bufN = 0;

    private void clearBuf() {
        bufN = 0;
        smoothed = Float.NaN;
    }

    private void push(int rssi, long now) {
        int keep = 0;
        for (int i = 0; i < bufN; i++) {
            if (now - bufT[i] <= WINDOW_MS) {
                bufT[keep] = bufT[i];
                bufR[keep++] = bufR[i];
            }
        }
        if (keep == bufT.length) {
            System.arraycopy(bufT, 1, bufT, 0, keep - 1);
            System.arraycopy(bufR, 1, bufR, 0, keep - 1);
            keep--;
        }
        bufT[keep] = now;
        bufR[keep++] = rssi;
        bufN = keep;
    }

    private float median(int from) {
        int n = bufN - from;
        int[] a = new int[n];
        System.arraycopy(bufR, from, a, 0, n);
        java.util.Arrays.sort(a);
        return n % 2 == 1 ? a[n / 2] : (a[n / 2 - 1] + a[n / 2]) / 2f;
    }

    private int state = STATE_UNKNOWN;
    private float smoothed = Float.NaN;
    private long farSince = 0;
    private long belowSince = 0;
    /** While unknown: a strong signal was seen, so a later weak one really is "leaving". */
    private boolean sawNear = false;
    private long lastScanAt = 0;
    private long lastUnlockAt = 0;
    private long lastLockAt = 0;

    /** Current signal average for the diagnostic log ("-" when there is none). */
    synchronized String smoothedForLog() {
        return Float.isNaN(smoothed) ? "-" : String.valueOf(Math.round(smoothed * 10) / 10f);
    }

    synchronized int state() {
        return state;
    }

    synchronized void resetToUnknown() {
        state = STATE_UNKNOWN;
        clearBuf();
        farSince = 0;
        belowSince = 0;
        sawNear = false;
    }

    /** Called when a scan starts: unknown again, silence counts from now. */
    synchronized void onScanStart(long now) {
        resetToUnknown();
        lastScanAt = now;
    }

    synchronized void onScanStopped() {
        resetToUnknown();
        lastScanAt = 0;
    }

    /** A silent scan was restarted while already armed: stay armed, forget the average. */
    synchronized void keepFarAfterRestart() {
        state = STATE_FAR;
        clearBuf();
        farSince = 0;
    }

    /** The scan was restarted on purpose right after an unlock: still next to the car. */
    /** A packet arrived that must not change anything (signal survey): only "still heard". */
    synchronized void touch(long now) {
        lastScanAt = now;
    }

    synchronized void keepNearAfterRestart(long now) {
        state = STATE_NEAR;
        clearBuf();
        farSince = 0;
        lastUnlockAt = now;
        lastScanAt = now;
    }

    /** Feed one BLE advertisement RSSI. Returns ACTION_*. */
    synchronized int onRssi(int rssi, long now, int openTh, int lockTh, long confirmMs, long graceMs, boolean snooze) {
        lastScanAt = now;
        push(rssi, now);
        smoothed = median(0);
        // Approach: the last few packets. One strong packet alone never opens.
        int from = Math.max(0, bufN - APPROACH_PACKETS);
        while (from < bufN - 1 && now - bufT[from] > APPROACH_MAX_AGE_MS) from++;
        boolean nearNow = bufN - from >= 2 && median(from) >= openTh;
        // Leaving: the whole window, and only once it holds enough packets.
        boolean farNow = !nearNow && bufN >= LEAVE_MIN_PACKETS
                && now - bufT[0] >= LEAVE_MIN_SPAN_MS && smoothed <= lockTh;
        if (nearNow) {
            farSince = 0;
            belowSince = 0;
            if (state == STATE_UNKNOWN) sawNear = true;
            if (state == STATE_FAR && (lastLockAt == 0 || now - lastLockAt >= UNLOCK_COOLDOWN_MS)) {
                state = STATE_NEAR;
                lastUnlockAt = now;
                return ACTION_UNLOCK;
            }
            return ACTION_NONE;
        }
        if (farNow) {
            if (farSince == 0) farSince = now;
            if (now - farSince < confirmMs) return ACTION_NONE;
            farSince = 0;
            if (state == STATE_UNKNOWN) {
                // First departure after a (re)start: lock only when the phone was seen
                // next to the car since then. A start that only ever hears a weak
                // signal (phone at home, car parked outside) must not lock a car the
                // user may just have opened from the app.
                state = STATE_FAR;
                if (snooze || !sawNear) return ACTION_NONE;
                lastLockAt = now;
                return ACTION_LOCK;
            }
            if (state == STATE_NEAR) {
                if (now - lastUnlockAt < graceMs) return ACTION_NONE;
                if (snooze) return ACTION_NONE;
                state = STATE_FAR;
                lastLockAt = now;
                return ACTION_LOCK;
            }
            return ACTION_NONE;
        }
        farSince = 0;
        if (state == STATE_UNKNOWN) {
            if (belowSince == 0) belowSince = now;
            else if (now - belowSince >= UNKNOWN_ARM_MS) state = STATE_FAR;
        }
        return ACTION_NONE;
    }

    /**
     * Periodic check for signal loss (no BLE advertisement for lostMs).
     * Caller must not call this while Bluetooth is off or scanning failed.
     */
    synchronized int onWatchdog(long now, long lostMs, long graceMs, boolean snooze) {
        if (lostMs <= 0 || lastScanAt == 0) return ACTION_NONE;
        if (now - lastScanAt < lostMs) return ACTION_NONE;
        // Forget the old average: otherwise the first weak packet after a long silence
        // is blended with the strong pre-silence value and could unlock from afar.
        clearBuf();
        if (state == STATE_UNKNOWN) {
            state = STATE_FAR;
            farSince = 0;
            return ACTION_NONE;
        }
        if (state != STATE_NEAR) return ACTION_NONE;
        if (now - lastUnlockAt < graceMs) return ACTION_NONE;
        if (snooze) return ACTION_NONE;
        state = STATE_FAR;
        farSince = 0;
        lastLockAt = now;
        lastScanAt = now;
        return ACTION_LOCK;
    }
}
