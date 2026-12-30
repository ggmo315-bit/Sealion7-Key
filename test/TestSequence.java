package com.gmkim.sealionremote;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;

public class TestSequence {
    static void check(boolean cond, String what) {
        if (!cond) throw new AssertionError("FAIL: " + what);
        System.out.println("ok  " + what);
    }

    static int cmdCount(String type) throws Exception {
        return count("counts", type);
    }

    static int count(String group, String type) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL("http://127.0.0.1:18999/cmdcount").openConnection();
        InputStream is = c.getInputStream();
        byte[] buf = new byte[4096];
        int n = is.read(buf);
        String text = new String(buf, 0, n, "UTF-8");
        Object o = Json.parse(text);
        Object counts = ((Map<?, ?>) o).get(group);
        if (!(counts instanceof Map)) return 0;
        Object v = ((Map<?, ?>) counts).get(type);
        return v == null ? 0 : (int) Double.parseDouble(String.valueOf(v));
    }

    public static void main(String[] args) throws Exception {
        Bangcle.load(java.nio.file.Files.newInputStream(java.nio.file.Paths.get("assets/bangcle_tables.bin")));
        BydApi api = new BydApi("user@example.com", "pass1234");
        api.baseUrl = "http://127.0.0.1:18999";
        api.login();
        String vin = BydApi.s(api.getVehicles().get(0).get("vin"));
        api.verifyControlPassword(vin, BydApi.pinHash("123456"));
        String pin = BydApi.pinHash("123456");

        // GPS nested "data" response is flattened
        Map<String, Object> g = BydApi.flattenGps(api.gps(vin));
        check(Math.abs(BydApi.dbl(g.get("latitude")) - 37.5) < 1e-9
                && Math.abs(BydApi.dbl(g.get("longitude")) - 127.0) < 1e-9,
                "GPS nested data merged (37.5, 127.0)");

        // 1) a failing step does not skip LOCKDOOR
        int lockBefore = cmdCount("LOCKDOOR");
        List<CommandSequence.Outcome> outs = CommandSequence.run(api, vin, pin,
                new String[]{"CLOSEWINDOW", "LOCKDOOR"}, new String[]{"창문 닫기", "잠금"},
                (Map<String, Object>) null, () -> true, 0L);
        check(outs.size() == 2, "two steps reported");
        check(!outs.get(0).ok, "CLOSEWINDOW failure reported (fake server FAIL_COMMANDS)");
        check(outs.get(1).type.equals("LOCKDOOR") && outs.get(1).ok, "LOCKDOOR still sent and succeeded");
        check(cmdCount("LOCKDOOR") == lockBefore + 1, "LOCKDOOR transmitted exactly once");

        // 2) poll-end session error does not re-send the trigger
        int openBefore = cmdCount("OPENDOOR");
        BydApi.CommandResult r = api.command(vin, "OPENDOOR", null, pin);
        check(r.success, "command succeeds after poll session recovery");
        check(cmdCount("OPENDOOR") == openBefore + 1,
                "OPENDOOR transmitted exactly once even after poll returned 1002");

        // 3) controlStatus unified parsing
        Map<String, Object> pending = new LinkedHashMap<>();
        pending.put("controlState", 0);
        check(BydApi.controlStatus(pending) == BydApi.CTRL_PENDING, "controlState 0 pending");
        Map<String, Object> ok = new LinkedHashMap<>();
        ok.put("controlState", 1);
        check(BydApi.controlStatus(ok) == BydApi.CTRL_SUCCESS, "controlState 1 success");
        Map<String, Object> resOnly = new LinkedHashMap<>();
        resOnly.put("result", 0);
        check(BydApi.controlStatus(resOnly) == BydApi.CTRL_UNKNOWN, "result-only is unknown");
        check(BydApi.isControlReady(resOnly), "result-only stops polling");

        // 4) connection dropped while polling: never "failed", never re-sent
        BydApi.CommandResult d = api.command(vin, "FINDCAR", null, pin);
        check(!d.success && d.unknown, "dropped poll connection reports unknown result");
        check(cmdCount("FINDCAR") == 1, "FINDCAR transmitted exactly once");
        check(api.command(vin, "CLOSETRUNK", null, pin).success, "short poll outage still ends in success");
        check(cmdCount("CLOSETRUNK") == 1, "CLOSETRUNK transmitted exactly once");

        // 5) a refused password is sent once, not on every background refresh
        for (int i = 0; i < 4; i++) {
            BydApi bad = new BydApi("wrong@example.com", "nope");
            bad.baseUrl = "http://127.0.0.1:18999";
            try {
                bad.login();
                check(false, "wrong password must fail");
            } catch (BydApi.ApiException e) {
                check(e.code.equals("3002"), "wrong password -> 3002 (#" + i + ")");
            }
            if (i == 2) BydApi.clearRejectedLogin(); // user presses login again
        }
        check(count("logins", "wrong@example.com") == 2, "server saw 2 attempts: first + manual retry");

        System.out.println("ALL SEQUENCE OK");
    }
}
