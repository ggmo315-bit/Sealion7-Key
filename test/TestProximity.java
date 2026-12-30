package com.gmkim.sealionremote;

public class TestProximity {
    static void check(boolean cond, String what) {
        if (!cond) throw new AssertionError("FAIL: " + what);
        System.out.println("ok  " + what);
    }

    // repeated strong samples (EMA needs a few) -> returns accumulated action seen
    static int strong(ProximityLogic l, long[] t, int open, int lock, long confirm, long grace, boolean snooze) {
        int r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 8; i++) {
            t[0] += 200;
            r |= l.onRssi(-60, t[0], open, lock, confirm, grace, snooze);
        }
        return r;
    }

    public static void main(String[] args) {
        final int OPEN = -75, LOCK = -88;
        final long CONFIRM = 1000, GRACE = 10000, LOST = 25000;

        // 1) restart next to the car: first strong signal must NOT unlock
        ProximityLogic l = new ProximityLogic();
        long t = 0;
        l.onScanStart(t);
        check(l.onRssi(-60, t += 100, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_NONE,
                "restart near car: no unlock on first strong signal");
        check(l.onRssi(-60, t += 100, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_NONE,
                "still unknown until car confirmed far");
        // walking away after restart still locks (safe), but never unlocks first
        int r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 10; i++) r |= l.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_LOCK, "unknown -> leaving locks after confirm");
        check(l.state() == ProximityLogic.STATE_FAR, "state far after weak signals");
        // cooldown after the lock, then coming back unlocks
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        long[] tt = {t};
        check(strong(l, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK,
                "approach from far unlocks");
        t = tt[0];

        // 2) leaving while near locks after confirm + grace
        t += GRACE + 1;
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 10; i++) r |= l.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_LOCK, "leaving locks after confirm");

        // 3) no flapping: strong signal right after lock does not unlock again
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 5; i++) r |= l.onRssi(-60, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE, "unlock cooldown blocks immediate re-unlock");
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        check(l.onRssi(-60, t += 200, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK,
                "unlock allowed after cooldown");

        // 4) signal loss while near: watchdog locks after lost time
        ProximityLogic l2 = new ProximityLogic();
        t = 1000;
        l2.onScanStart(t);
        for (int i = 0; i < 10; i++) l2.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(l2.state() == ProximityLogic.STATE_FAR, "setup far");
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        tt[0] = t;
        check(strong(l2, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK, "setup near");
        t = tt[0];
        check(l2.onWatchdog(t + LOST - 1000, LOST, GRACE, false) == ProximityLogic.ACTION_NONE, "watchdog before lost time");
        check(l2.onWatchdog(t + LOST + 100, LOST, GRACE, false) == ProximityLogic.ACTION_LOCK, "signal loss while near locks");
        check(l2.onWatchdog(t + LOST + 2000, LOST, GRACE, false) == ProximityLogic.ACTION_NONE, "watchdog does not repeat");

        // 5) silence while unknown arms far without locking; then approach unlocks
        ProximityLogic l3 = new ProximityLogic();
        t = 5000;
        l3.onScanStart(t);
        check(l3.onWatchdog(t + LOST + 100, LOST, GRACE, false) == ProximityLogic.ACTION_NONE, "silence while unknown: no lock");
        check(l3.state() == ProximityLogic.STATE_FAR, "silence while unknown arms far");
        tt[0] = t + LOST + 200;
        check(strong(l3, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK,
                "approach after silent far unlocks");

        // 6) grace and snooze suppress lock while near
        ProximityLogic l4 = new ProximityLogic();
        t = 10000;
        l4.onScanStart(t);
        for (int i = 0; i < 10; i++) l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        tt[0] = t;
        check(strong(l4, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK, "unlock");
        t = tt[0];
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 10; i++) r |= l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE, "grace suppresses lock right after unlock");
        t += GRACE;
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 10; i++) r |= l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, true);
        check(r == ProximityLogic.ACTION_NONE, "snooze suppresses lock");
        for (int i = 0; i < 10; i++) r |= l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_LOCK, "locks once snooze is over");

        // 7) reset (bluetooth off / scan failure) forgets near without locking
        ProximityLogic l5 = new ProximityLogic();
        t = 20000;
        l5.onScanStart(t);
        for (int i = 0; i < 10; i++) l5.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        tt[0] = t;
        strong(l5, tt, OPEN, LOCK, CONFIRM, GRACE, false);
        t = tt[0];
        l5.resetToUnknown();
        tt[0] = t;
        check(strong(l5, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_NONE,
                "reset to unknown: strong signal does not unlock");
        check(l5.onWatchdog(tt[0] + LOST + 500, LOST, GRACE, false) == ProximityLogic.ACTION_NONE,
                "reset to unknown: silence does not lock");
        tt[0] = tt[0] + LOST + 600;
        check(strong(l5, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK,
                "after silent far, approach unlocks");

        // 8) weak signal after a long silence must not reuse the old strong average
        ProximityLogic l6 = new ProximityLogic();
        t = 30000;
        l6.onScanStart(t);
        for (int i = 0; i < 10; i++) l6.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        tt[0] = t;
        check(strong(l6, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK, "setup near again");
        t = tt[0] + LOST + 100;
        check(l6.onWatchdog(t, LOST, GRACE, false) == ProximityLogic.ACTION_LOCK, "silence locks");
        t += ProximityLogic.UNLOCK_COOLDOWN_MS + 1000;
        check(l6.onRssi(-85, t, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_NONE,
                "weak signal after silence does not unlock");

        System.out.println("ALL PROXIMITY OK");
    }
}
