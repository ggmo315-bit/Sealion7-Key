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
        for (int i = 0; i < 60; i++) r |= l.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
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
        for (int i = 0; i < 60; i++) r |= l.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_LOCK, "leaving locks after confirm");

        // 3) no flapping: strong signal right after lock does not unlock again
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 5; i++) r |= l.onRssi(-60, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE, "unlock cooldown blocks immediate re-unlock");
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        l.onRssi(-60, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(l.onRssi(-60, t += 200, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK,
                "unlock allowed after cooldown");

        // 4) signal loss while near: watchdog locks after lost time
        ProximityLogic l2 = new ProximityLogic();
        t = 1000;
        l2.onScanStart(t);
        for (int i = 0; i < 60; i++) l2.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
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
        for (int i = 0; i < 60; i++) l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        tt[0] = t;
        check(strong(l4, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK, "unlock");
        t = tt[0];
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 40; i++) r |= l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE, "grace suppresses lock right after unlock");
        t += GRACE;
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 60; i++) r |= l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, true);
        check(r == ProximityLogic.ACTION_NONE, "snooze suppresses lock");
        for (int i = 0; i < 60; i++) r |= l4.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_LOCK, "locks once snooze is over");

        // 7) reset (bluetooth off / scan failure) forgets near without locking
        ProximityLogic l5 = new ProximityLogic();
        t = 20000;
        l5.onScanStart(t);
        for (int i = 0; i < 60; i++) l5.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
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
        for (int i = 0; i < 60; i++) l6.onRssi(-95, t += 200, OPEN, LOCK, CONFIRM, GRACE, false);
        t += ProximityLogic.UNLOCK_COOLDOWN_MS;
        tt[0] = t;
        check(strong(l6, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK, "setup near again");
        t = tt[0] + LOST + 100;
        check(l6.onWatchdog(t, LOST, GRACE, false) == ProximityLogic.ACTION_LOCK, "silence locks");
        t += ProximityLogic.UNLOCK_COOLDOWN_MS + 1000;
        check(l6.onRssi(-85, t, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_NONE,
                "weak signal after silence does not unlock");

        // 11) restart far from the car (only weak signals): arms without sending a lock
        ProximityLogic l9 = new ProximityLogic();
        t = 60000;
        l9.onScanStart(t);
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 60; i++) r |= l9.onRssi(-98, t += 300, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE && l9.state() == ProximityLogic.STATE_FAR,
                "restart with only a weak signal: armed, no lock sent");

        // 10) after a restart inside radio range (never silent, never weak): a signal
        //     that stays below the open threshold arms it, a strong one does not
        ProximityLogic l7 = new ProximityLogic();
        t = 40000;
        l7.onScanStart(t);
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 50; i++) r |= l7.onRssi(-82, t += 300, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE && l7.state() == ProximityLogic.STATE_UNKNOWN,
                "unknown + mid signal for 15 s: still unknown, nothing sent");
        for (int i = 0; i < 20; i++) r |= l7.onRssi(-82, t += 300, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE && l7.state() == ProximityLogic.STATE_FAR,
                "unknown + mid signal for 20 s: armed without sending a lock");
        tt[0] = t;
        check(strong(l7, tt, OPEN, LOCK, CONFIRM, GRACE, false) == ProximityLogic.ACTION_UNLOCK,
                "approach after mid-signal arming unlocks");
        ProximityLogic l8 = new ProximityLogic();
        t = 50000;
        l8.onScanStart(t);
        r = ProximityLogic.ACTION_NONE;
        for (int i = 0; i < 200; i++) r |= l8.onRssi(-65, t += 300, OPEN, LOCK, CONFIRM, GRACE, false);
        check(r == ProximityLogic.ACTION_NONE && l8.state() == ProximityLogic.STATE_UNKNOWN,
                "restart next to the car: a minute of strong signal never arms or unlocks");

        // 9) random walks with noisy signal and silences: the safety rules always hold
        java.util.Random rnd = new java.util.Random(7);
        int unlocks = 0, locks = 0;
        for (int run = 0; run < 300; run++) {
            ProximityLogic m = new ProximityLogic();
            long now = 1000 + run;
            m.onScanStart(now);
            long lastLock = -1, lastUnlock = -1;
            boolean wasFar = false;
            double dist = rnd.nextDouble() * 40;
            for (int step = 0; step < 2000; step++) {
                now += 100 + rnd.nextInt(900);
                dist = Math.max(0.5, Math.min(60, dist + (rnd.nextDouble() - 0.5) * 6));
                boolean snooze = rnd.nextInt(50) == 0;
                int before = m.state();
                int act;
                boolean heard = dist < 35 && rnd.nextInt(4) != 0;
                if (heard) {
                    int rssi = (int) Math.round(-55 - 22 * Math.log10(dist) + rnd.nextGaussian() * 5);
                    act = m.onRssi(rssi, now, OPEN, LOCK, CONFIRM, GRACE, snooze);
                } else {
                    act = m.onWatchdog(now, LOST, GRACE, snooze);
                }
                if (before == ProximityLogic.STATE_FAR) wasFar = true;
                if (act == ProximityLogic.ACTION_UNLOCK) {
                    unlocks++;
                    if (before != ProximityLogic.STATE_FAR || !wasFar)
                        throw new AssertionError("FAIL: unlock without a confirmed far state");
                    if (!heard) throw new AssertionError("FAIL: unlock without a signal");
                    if (lastLock >= 0 && now - lastLock < ProximityLogic.UNLOCK_COOLDOWN_MS)
                        throw new AssertionError("FAIL: unlock inside the cooldown");
                    lastUnlock = now;
                } else if (act == ProximityLogic.ACTION_LOCK) {
                    locks++;
                    if (snooze) throw new AssertionError("FAIL: lock while snoozed");
                    if (before == ProximityLogic.STATE_FAR) throw new AssertionError("FAIL: lock repeated while far");
                    if (lastUnlock >= 0 && now - lastUnlock < GRACE)
                        throw new AssertionError("FAIL: lock inside the grace time");
                    lastLock = now;
                }
            }
        }
        check(unlocks > 100 && locks > 100, "random walks keep every safety rule (" + unlocks + " unlocks, " + locks + " locks)");

        System.out.println("ALL PROXIMITY OK");
    }
}
