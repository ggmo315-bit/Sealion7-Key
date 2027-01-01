package com.gmkim.sealionremote;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** The main screen opens, and the signal survey dialog works. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 27, manifest = "AndroidManifest.xml", packageName = "com.gmkim.sealionremote")
public class RoboUi {
    private static void buttons(View v, List<Button> out) {
        if (v instanceof Button) out.add((Button) v);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) buttons(g.getChildAt(i), out);
        }
    }

    @Test
    public void surveyDialog() throws Exception {
        Context c = RuntimeEnvironment.application;
        assertTrue(Prefs.save(c, "user@example.com", "pw", "123456"));
        Prefs.setProxDevice(c, "car", "AA:BB:CC:DD:EE:FF");
        Prefs.setProxEnabled(c, true);
        MainActivity a = Robolectric.buildActivity(MainActivity.class).create().start().resume().get();
        System.out.println("ok  main screen opens");
        ProximityService.running = true;
        Method m = MainActivity.class.getDeclaredMethod("openMeasureDialog");
        m.setAccessible(true);
        m.invoke(a);
        AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("survey dialog shown", d);
        assertTrue(d.isShowing());
        List<Button> bs = new ArrayList<>();
        buttons(d.getWindow().getDecorView(), bs);
        Button walk = null;
        for (Button b : bs) if (b.getText().toString().startsWith("3 ")) walk = b;
        assertNotNull("position buttons present", walk);
        walk.performClick();
        assertTrue(ProximityService.measuring());
        String log = new String(java.nio.file.Files.readAllBytes(DiagLog.file(c).toPath()), "UTF-8");
        assertTrue(log, log.contains("m MARK 3"));
        d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertFalse(ProximityService.measuring());
        ProximityService.running = false;
        System.out.println("ALL UI OK");
    }
}
