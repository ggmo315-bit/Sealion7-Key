package com.gmkim.sealionremote;

import java.io.BufferedReader;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Replays a walk recorded with the app's signal survey through the real logic:
 * sit in the car, stand at the door, walk away, wait, walk back, stand at the door.
 */
public class TestTrace {
    static final int OPEN = -62, LOCK = -75;

    static void check(boolean cond, String what) {
        if (!cond) throw new AssertionError("FAIL: " + what);
        System.out.println("ok  " + what);
    }

    static void replay(List<long[]> rows, long stepMs, String name) {
        ProximityLogic l = new ProximityLogic();
        long base = 100000;
        l.onScanStart(base);
        l.keepNearAfterRestart(base - 60000);
        long last = -100000, lockAt = -1, openAt = -1, walkOut = -1, walkBack = -1;
        int locks = 0, opens = 0;
        char lockPlace = '-', openPlace = '-';
        for (long[] r : rows) {
            if (r[1] == 3 && walkOut < 0) walkOut = r[0];
            if (r[1] == 5 && walkBack < 0) walkBack = r[0];
            if (r[0] - last < stepMs) continue;
            last = r[0];
            int a = l.onRssi((int) r[2], base + r[0], OPEN, LOCK, 1000, 10000, false);
            if (a == ProximityLogic.ACTION_LOCK) {
                locks++;
                lockAt = r[0];
                lockPlace = (char) ('0' + r[1]);
            } else if (a == ProximityLogic.ACTION_UNLOCK) {
                opens++;
                openAt = r[0];
                openPlace = (char) ('0' + r[1]);
            }
        }
        check(locks == 1 && (lockPlace == '3' || lockPlace == '4'),
                name + ": locks once, while away (place " + lockPlace + ", "
                        + (lockAt - walkOut) / 1000 + " s after starting to walk)");
        check(lockAt - walkOut <= 40000, name + ": lock within 40 s of walking away");
        check(opens == 1 && openPlace == '5',
                name + ": opens once, on the way back (" + (openAt - walkBack) / 1000 + " s after turning back)");
    }

    public static void main(String[] args) throws Exception {
        List<long[]> rows = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new FileReader("test/data/walk_20270101.csv"))) {
            String s;
            while ((s = br.readLine()) != null) {
                if (s.startsWith("#") || s.isEmpty()) continue;
                String[] p = s.split(",");
                rows.add(new long[]{Long.parseLong(p[0]), Long.parseLong(p[1]), Long.parseLong(p[2])});
            }
        }
        check(rows.size() > 500, "trace loaded (" + rows.size() + " packets)");
        replay(rows, 0, "all packets");
        replay(rows, 1000, "1 packet/s");
        replay(rows, 2000, "1 packet/2s");
        System.out.println("ALL TRACE OK");
    }
}
