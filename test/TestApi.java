package com.gmkim.sealionremote;

import java.util.*;

public class TestApi {
    public static void main(String[] args) throws Exception {
        Bangcle.load(java.nio.file.Files.newInputStream(java.nio.file.Paths.get("assets/bangcle_tables.bin")));
        BydApi api = new BydApi("user@example.com", "pass1234");
        api.baseUrl = "http://127.0.0.1:18999";
        api.login();
        System.out.println("login ok");
        List<Map<String,Object>> v = api.getVehicles();
        System.out.println("vehicles=" + v.size() + " vin=" + BydApi.s(v.get(0).get("vin")));
        String vin = BydApi.s(v.get(0).get("vin"));
        Map<String,Object> rt = api.realtime(vin, "1");
        System.out.println("elecPercent=" + BydApi.s(rt.get("elecPercent")) + " endurance=" + BydApi.s(rt.get("enduranceMileage")));
        Map<String,Object> g = api.gps(vin);
        System.out.println("gps=" + BydApi.s(g.get("latitude")) + "," + BydApi.s(g.get("longitude")));
        api.verifyControlPassword(vin, BydApi.pinHash("123456"));
        BydApi.CommandResult c = api.command(vin, "LOCKDOOR", null, BydApi.pinHash("123456"));
        System.out.println("cmd success=" + c.success + " msg=" + c.message);
        Map<String,Object> p = new LinkedHashMap<>();
        p.put("mainSettingTemp", 6); p.put("copilotSettingTemp", 6);
        p.put("cycleMode", 2); p.put("timeSpan", 3); p.put("remoteMode", 4);
        p.put("airAccuracy", 1); p.put("airConditioningMode", 1); p.put("airSet", null);
        BydApi.CommandResult c2 = api.command(vin, "OPENAIR", p, BydApi.pinHash("123456"));
        System.out.println("climate success=" + c2.success);
        System.out.println("ALL API OK");
    }
}
