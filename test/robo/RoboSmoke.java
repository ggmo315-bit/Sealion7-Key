package com.gmkim.sealionremote;

import static org.junit.Assert.*;

import android.app.Notification;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;

/**
 * Runs the real service, notification and button code on the JVM (Robolectric),
 * with simulated Bluetooth packets. Proximity runs in "test only" mode, so no
 * network is needed. This is the check that runs before every release.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 27, manifest = "AndroidManifest.xml", packageName = "com.gmkim.sealionremote")
public class RoboSmoke {
    static final String ADDR = "AA:BB:CC:DD:EE:FF";

    private Context c;
    private ProximityService svc;

    private Object field(String name) throws Exception {
        Field f = ProximityService.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(svc);
    }

    private void idle() throws Exception {
        // Each looper has its own clock here: bring the service threads up to "now".
        long now = Robolectric.getForegroundThreadScheduler().getCurrentTime();
        for (int i = 0; i < 6; i++) {
            Shadows.shadowOf(((Handler) field("bleH")).getLooper()).getScheduler().advanceTo(now);
            Shadows.shadowOf(((Handler) field("netH")).getLooper()).getScheduler().advanceTo(now);
            Robolectric.getForegroundThreadScheduler().advanceBy(0, java.util.concurrent.TimeUnit.MILLISECONDS);
        }
    }

    private void advance(long ms) {
        Robolectric.getForegroundThreadScheduler().advanceBy(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
    }

    private void rssi(int value, int times, long stepMs) throws Exception {
        Method m = ProximityService.class.getDeclaredMethod("handleScanResult", ScanResult.class);
        m.setAccessible(true);
        BluetoothDevice d = BluetoothAdapter.getDefaultAdapter().getRemoteDevice(ADDR);
        for (int i = 0; i < times; i++) {
            advance(stepMs);
            m.invoke(svc, new ScanResult(d, null, value, SystemClock.elapsedRealtimeNanos()));
            idle();
        }
    }

    private String text(View root, int id) {
        return ((TextView) root.findViewById(id)).getText().toString();
    }

    private View statusView() {
        Notification n = Notifier.buildStatus(c, "상태", false);
        assertNotNull("expanded notification view", n.bigContentView);
        return n.bigContentView.apply(c, new FrameLayout(c));
    }

    private String diag() throws Exception {
        return new String(Files.readAllBytes(DiagLog.file(c).toPath()), "UTF-8");
    }

    @Test
    public void serviceNotificationAndProximity() throws Exception {
        c = RuntimeEnvironment.application;
        advance(100000);

        // --- notification layout inflates and shows the three buttons
        View v = statusView();
        assertEquals("출차\n준비하기", text(v, R.id.nb_depart));
        assertEquals("문 상태 모름\n눌러서 잠금", text(v, R.id.nb_door));
        assertEquals("근접 자동화\n꺼짐", text(v, R.id.nb_prox));
        System.out.println("ok  notification inflates with 3 buttons");

        // --- service start with an account, proximity in test-only mode
        assertTrue(Prefs.save(c, "user@example.com", "pw", "123456"));
        assertTrue(Prefs.hasAccount(c));
        Prefs.setProxDevice(c, "car", ADDR);
        Prefs.setProxEnabled(c, true);
        Prefs.setProxDryRun(c, true);
        Prefs.setNotifBg(c, true);
        Intent start = new Intent(c, ProximityService.class).setAction(ProximityService.ACTION_START);
        ServiceController<ProximityService> sc = Robolectric.buildService(ProximityService.class, start);
        svc = sc.create().startCommand(0, 1).get();
        idle();
        assertTrue("service running", ProximityService.running);
        assertEquals("근접 자동화\n켜짐", text(statusView(), R.id.nb_prox));
        System.out.println("ok  service starts, state=" + ProximityService.proxState);

        // --- restart far from the car: weak packets arm it without any lock
        rssi(-96, 30, 500);
        assertFalse("no lock when only a weak signal was heard", Prefs.actionLog(c).contains("이탈 감지"));
        assertTrue(ProximityService.proxState, ProximityService.proxState.startsWith("떨어져 있음"));
        System.out.println("ok  weak-only start arms without locking");

        // --- approach: unlock event (test-only → logged, nothing sent)
        rssi(-55, 6, 400);
        assertTrue(Prefs.actionLog(c), Prefs.actionLog(c).contains("접근 감지"));
        assertTrue(ProximityService.proxState, ProximityService.proxState.startsWith("차 옆"));
        assertTrue(diag(), diag().contains("proximity unlock begin"));
        System.out.println("ok  approach detected -> " + ProximityService.proxState);

        // --- leave after the grace time: lock event
        advance(11000);
        rssi(-95, 30, 500);
        assertTrue(Prefs.actionLog(c), Prefs.actionLog(c).contains("이탈 감지"));
        assertTrue(ProximityService.proxState.startsWith("떨어져 있음"));
        System.out.println("ok  leaving detected -> " + ProximityService.proxState);

        // --- come back inside the cooldown: nothing; after it: unlock again
        rssi(-60, 4, 400);
        assertTrue("cooldown holds", ProximityService.proxState.startsWith("떨어져 있음"));
        advance(31000);
        rssi(-60, 3, 400);
        assertTrue(ProximityService.proxState.startsWith("차 옆"));
        System.out.println("ok  cooldown then unlock");

        // --- a moving car: a "leaving" seen by the radio sends nothing and stays "near"
        java.util.Map<String, Object> drive = new java.util.HashMap<>();
        drive.put("speed", "42");
        Field ls0 = ProximityService.class.getDeclaredField("lastStatus");
        ls0.setAccessible(true);
        Field at0 = ProximityService.class.getDeclaredField("lastStatusAtMs");
        at0.setAccessible(true);
        Object keepS = ls0.get(null);
        long keepAt = at0.getLong(null);
        ls0.set(null, drive);
        at0.setLong(null, System.currentTimeMillis());
        advance(11000);
        rssi(-95, 30, 500);
        assertTrue(diag(), diag().contains("lock skipped: driving"));
        assertTrue(ProximityService.proxState, ProximityService.proxState.startsWith("차 옆"));
        ls0.set(null, keepS);
        at0.setLong(null, keepAt);
        rssi(-55, 4, 400);
        System.out.println("ok  driving: no lock, stays near");

        // --- car audio connected: the leaving is held three times, the fourth locks anyway
        ProximityService.carAudioForTest = true;
        int locksBefore = diag().split("proximity lock begin").length;
        for (int i = 0; i < 3; i++) {
            advance(11000);
            rssi(-95, 30, 500);
            assertTrue(ProximityService.proxState, ProximityService.proxState.startsWith("차 옆"));
        }
        assertTrue(diag(), diag().contains("lock held: car audio connected, count=3"));
        rssi(-55, 4, 400);
        advance(11000);
        rssi(-95, 30, 500);
        assertTrue("a strong signal resets the count", diag().contains("count=1 lost=false"));
        ProximityService.carAudioForTest = false;
        rssi(-55, 4, 400);
        System.out.println("ok  car audio connected: automatic lock is held (" 
                + (diag().split("proximity lock begin").length - locksBefore) + " tries)");

        // --- bluetooth reconnect: off, then on again by itself, never left off
        Method cyc = ProximityService.class.getDeclaredMethod("cycleBluetoothForReconnect");
        cyc.setAccessible(true);
        Shadows.shadowOf(BluetoothAdapter.getDefaultAdapter()).setEnabled(true);
        cyc.invoke(svc);
        assertTrue(diag(), diag().contains("bt reconnect: disable=true"));
        advance(11000);
        idle();
        assertTrue("bluetooth is on again", BluetoothAdapter.getDefaultAdapter().isEnabled());
        Field cycling = ProximityService.class.getDeclaredField("btCycling");
        cycling.setAccessible(true);
        cycling.setBoolean(svc, false);
        System.out.println("ok  bluetooth reconnect turns bluetooth back on");

        // --- signal survey: packets are recorded, nothing is sent, the state stays
        String before = ProximityService.proxState;
        int acts = Prefs.actionLog(c).split("이탈 감지").length;
        ProximityService.measureMark(c, "3");
        rssi(-99, 12, 400);
        advance(20000);
        Method wd0 = ProximityService.class.getDeclaredMethod("watchdogCheck");
        wd0.setAccessible(true);
        wd0.invoke(svc);
        idle();
        assertEquals(12, ProximityService.measureCount);
        assertEquals(before, ProximityService.proxState);
        assertEquals("no lock during a survey", acts, Prefs.actionLog(c).split("이탈 감지").length);
        assertTrue(diag().contains("m 3 -99"));
        ProximityService.measureStop(c);
        rssi(-60, 2, 400);
        System.out.println("ok  signal survey records without acting");

        // --- signal vanishes while near: watchdog locks
        advance(11000 + Prefs.proxLostSec(c) * 1000L);
        Shadows.shadowOf(BluetoothAdapter.getDefaultAdapter()).setEnabled(true);
        Field scanning = ProximityService.class.getDeclaredField("bleScanning");
        scanning.setAccessible(true);
        scanning.setBoolean(svc, true);
        Method wd = ProximityService.class.getDeclaredMethod("watchdogCheck");
        wd.setAccessible(true);
        wd.invoke(svc);
        idle();
        assertTrue(diag(), diag().contains("lostSignal=true"));
        assertTrue(ProximityService.proxState.startsWith("떨어져 있음"));
        System.out.println("ok  signal loss locks");

        // --- notification button: proximity off keeps the service and the notification
        sc.withIntent(new Intent(c, ProximityService.class).setAction(ProximityService.ACTION_TOGGLE_PROX))
                .startCommand(0, 2);
        idle();
        assertFalse(Prefs.proxEnabled(c));
        assertTrue(Prefs.notifBg(c));
        assertTrue("service still running", ProximityService.running);
        assertEquals("근접 자동화\n꺼짐", text(statusView(), R.id.nb_prox));
        System.out.println("ok  proximity toggle off keeps the notification");

        // --- door button shows "sending" while a lock is pending
        Notifier.setPending("lock", 60000);
        assertEquals("문\n보내는 중…", text(statusView(), R.id.nb_door));
        Notifier.clearPending("lock");
        System.out.println("ok  door button pending text");

        // --- the result of a command is the first line of the notification
        ProximityService.showResult("출차 준비 완료");
        ProximityService.refreshNotification();
        assertTrue(text(statusView(), R.id.nb_depart), text(statusView(), R.id.nb_depart).startsWith("출차"));
        Method nt = ProximityService.class.getDeclaredMethod("notificationText");
        nt.setAccessible(true);
        String shown = (String) nt.invoke(svc);
        assertTrue(shown, shown.startsWith("▶ 출차 준비 완료"));
        assertFalse("an empty answer never shows 0% / 0km", shown.contains("0km"));
        System.out.println("ok  result line on top: " + shown.split("\n")[0]);

        // --- depart button: once the climate runs, a tap cancels (climate off)
        java.util.Map<String, Object> on = new java.util.HashMap<>();
        on.put("airRunState", 1);
        Field ls = ProximityService.class.getDeclaredField("lastStatus");
        ls.setAccessible(true);
        Field lsAt = ProximityService.class.getDeclaredField("lastStatusAtMs");
        lsAt.setAccessible(true);
        Object oldStatus = ls.get(null);
        long oldAt = lsAt.getLong(null);
        ls.set(null, on);
        lsAt.setLong(null, System.currentTimeMillis());
        assertEquals("출차 준비됨\n눌러서 취소", text(statusView(), R.id.nb_depart));
        Notifier.setPending("depart_cancel", 60000);
        assertEquals("출차 취소\n보내는 중…", text(statusView(), R.id.nb_depart));
        Notifier.clearPending("depart_cancel");
        ls.set(null, oldStatus);
        lsAt.setLong(null, oldAt);
        assertEquals("출차\n준비하기", text(statusView(), R.id.nb_depart));
        System.out.println("ok  depart button turns into cancel while the climate runs");

        // --- a button command handed to the service ends (no network here → reported as failed)
        sc.withIntent(new Intent(c, ProximityService.class).setAction(ProximityService.ACTION_RUN)
                .putExtra(ProximityService.EXTRA_RUN_ID, "lock")).startCommand(0, 3);
        long until = System.currentTimeMillis() + 60000;
        while (System.currentTimeMillis() < until && !diag().contains("btn fail") && !diag().contains("btn ok")) {
            Thread.sleep(300);
            idle();
        }
        assertTrue(diag(), diag().contains("btn lock start"));
        assertTrue("command finished", diag().contains("btn fail") || diag().contains("btn ok"));
        assertTrue("service survives the command", ProximityService.running);
        System.out.println("ok  button command runs inside the service and ends");

        sc.destroy();
        assertFalse(ProximityService.running);
        System.out.println("ALL ROBO OK");
    }
}
