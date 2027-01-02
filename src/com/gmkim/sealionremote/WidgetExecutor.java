package com.gmkim.sealionremote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Runs a widget's remote command in the background without opening the app. */
final class WidgetExecutor {
    private static volatile boolean tablesLoaded = false;

    private WidgetExecutor() {
    }

    /** Runs the action; true when every step succeeded. */
    static boolean run(Context ctx, String actionId) {
        ok.set(false);
        DiagLog.log(ctx, "btn", actionId + " start");
        runInner(ctx, actionId);
        return ok.get();
    }

    private static final ThreadLocal<Boolean> ok = new ThreadLocal<Boolean>() {
        @Override
        protected Boolean initialValue() {
            return false;
        }
    };

    private static void runInner(Context ctx, String actionId) {
        Context c = ctx.getApplicationContext();
        String label = labelFor(actionId);
        try {
            if (!Prefs.hasAccount(c)) {
                fail(c, label + ": 앱을 열어 로그인해 주세요");
                return;
            }
            ensureTables(c);
            String email = Prefs.email(c);
            String pw = Prefs.password(c);
            if (email == null || email.isEmpty() || pw == null || pw.isEmpty()) {
                fail(c, label + ": 앱을 열어 다시 로그인해 주세요");
                return;
            }
            String pin = Prefs.pin(c);
            if (pin == null || pin.isEmpty()) {
                fail(c, label + ": 앱에서 제어 PIN을 먼저 설정해 주세요");
                return;
            }
            BydApi api = new BydApi(email, pw.trim());
            Country.byKey(Prefs.country(c)).applyTo(api);
            api.login();
            List<Map<String, Object>> vehicles = api.getVehicles();
            if (vehicles.isEmpty()) {
                fail(c, label + ": 계정에 등록된 차량이 없어요");
                return;
            }
            Map<String, Object> vehicle = chooseVehicle(c, vehicles);
            if (vehicle == null) {
                fail(c, label + ": 앱에서 제어할 차량을 선택해 주세요");
                return;
            }
            String vin = BydApi.s(vehicle.get("vin"));
            String pinHash = Crypto.md5Hex(pin);
            PinGuard.verify(c, api, vin, pinHash);

            List<String> types = new ArrayList<>();
            List<String> labels = new ArrayList<>();
            List<Map<String, Object>> params = new ArrayList<>();
            if ("depart".equals(actionId)) {
                List<String> acts = Prefs.macroActions(c, "depart");
                for (String act : acts) {
                    String t = macroType(act);
                    if (t == null) continue;
                    types.add(t);
                    labels.add(macroLabel(act));
                    params.add(macroParams(c, act));
                }
            } else if ("lock".equals(actionId)) {
                if (Prefs.lockCloseTrunk(c)) {
                    types.add("CLOSETRUNK");
                    labels.add("트렁크 닫기");
                    params.add(null);
                }
                if (Prefs.lockCloseWindows(c)) {
                    types.add("CLOSEWINDOW");
                    labels.add("창문 닫기");
                    params.add(null);
                }
                types.add("LOCKDOOR");
                labels.add("잠금");
                params.add(null);
            } else if ("depart_cancel".equals(actionId)) {
                // Undo a depart: climate off, then lock again (this also folds the mirrors).
                types.add("CLOSEAIR");
                labels.add("공조 끄기");
                params.add(null);
                types.add("LOCKDOOR");
                labels.add("잠금");
                params.add(null);
            } else if ("air_on".equals(actionId)) {
                types.add("OPENAIR");
                labels.add("공조 켜기");
                params.add(climateParams(c));
            } else {
                String t = "unlock".equals(actionId) ? "OPENDOOR"
                        : "air_off".equals(actionId) ? "CLOSEAIR" : null;
                if (t == null) return;
                types.add(t);
                labels.add(label);
                params.add(null);
            }
            if (types.isEmpty()) {
                fail(c, label + ": 실행할 동작이 없어요");
                return;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object>[] paramArr = params.toArray(new Map[0]);
            List<CommandSequence.Outcome> outcomes = CommandSequence.run(
                    api, vin, pinHash,
                    types.toArray(new String[0]), labels.toArray(new String[0]),
                    paramArr, null, 400);
            // Steps that clearly failed are sent once more on a brand-new login, which is
            // what restarting the app does. Never after a PIN problem (account lock risk),
            // and never a step whose result is merely unknown (it may have been done).
            List<Integer> redo = new ArrayList<>();
            for (int i = 0; i < outcomes.size(); i++) {
                CommandSequence.Outcome o = outcomes.get(i);
                if (!o.ok && !o.unknown && !o.skipped && (o.why == null || !o.why.contains("PIN"))) redo.add(i);
            }
            if (!redo.isEmpty()) {
                try {
                    DiagLog.log(c, "btn", actionId + " retry after fresh login: " + redo.size() + " step(s), first="
                            + outcomes.get(redo.get(0)).why);
                    Thread.sleep(2000);
                    BydApi api2 = new BydApi(email, pw.trim());
                    Country.byKey(Prefs.country(c)).applyTo(api2);
                    api2.login();
                    PinGuard.verify(c, api2, vin, pinHash);
                    String[] t2 = new String[redo.size()];
                    String[] l2 = new String[redo.size()];
                    @SuppressWarnings("unchecked")
                    Map<String, Object>[] p2 = new Map[redo.size()];
                    for (int k = 0; k < redo.size(); k++) {
                        t2[k] = types.get(redo.get(k));
                        l2[k] = labels.get(redo.get(k));
                        p2[k] = params.get(redo.get(k));
                    }
                    List<CommandSequence.Outcome> again = CommandSequence.run(api2, vin, pinHash, t2, l2, p2, null, 400);
                    outcomes = new ArrayList<>(outcomes);
                    for (int k = 0; k < again.size(); k++) outcomes.set(redo.get(k), again.get(k));
                } catch (Exception e) {
                    DiagLog.log(c, "btn", actionId + " retry failed: " + describe(e));
                }
            }
            boolean allOk = true;
            boolean anyUnknown = false;
            String firstProblem = null;
            for (CommandSequence.Outcome o : outcomes) {
                if (!o.ok) {
                    allOk = false;
                    if (o.unknown) anyUnknown = true;
                    if (firstProblem == null) {
                        firstProblem = o.label + (o.unknown ? " 결과 확인 필요" : " 실패" + (o.why != null && !o.why.isEmpty() ? ": " + o.why : ""));
                    }
                }
            }
            if (allOk) {
                succeed(c, label + " 완료", soundFor(actionId));
            } else if (anyUnknown) {
                failWithSound(c, label + " · " + firstProblem, R.raw.snd_ok);
            } else {
                fail(c, label + " · " + firstProblem);
            }
        } catch (Exception e) {
            fail(c, label + " 실패: " + describe(e));
        }
    }

    private static String describe(Exception e) {
        if (e instanceof BydApi.ApiException) return BydApi.describeError((BydApi.ApiException) e);
        String m = e.getMessage();
        return (m == null || m.isEmpty()) ? e.getClass().getSimpleName() : m;
    }

    private static synchronized void ensureTables(Context c) throws Exception {
        if (tablesLoaded) return;
        try (InputStream in = c.getAssets().open("bangcle_tables.bin")) {
            Bangcle.load(in);
        }
        tablesLoaded = true;
    }

    private static Map<String, Object> chooseVehicle(Context c, List<Map<String, Object>> vs) {
        if (vs.size() == 1) return vs.get(0);
        String saved = Prefs.selectedVin(c);
        if (saved != null && !saved.isEmpty()) {
            for (Map<String, Object> m : vs) {
                if (saved.equals(BydApi.s(m.get("vin")))) return m;
            }
        }
        return null;
    }

    private static String labelFor(String actionId) {
        switch (actionId) {
            case "depart": return "출차 준비";
            case "depart_cancel": return "출차 취소";
            case "unlock": return "잠금 해제";
            case "lock": return "잠금";
            case "air_on": return "공조 켜기";
            case "air_off": return "공조 끄기";
            default: return actionId;
        }
    }

    private static String macroType(String act) {
        switch (act) {
            case "unlock": return "OPENDOOR";
            case "lock": return "LOCKDOOR";
            case "air_on": return "OPENAIR";
            case "air_off": return "CLOSEAIR";
            case "seat_driver_heat_hi":
            case "seat_driver_heat_lo":
            case "seat_pass_heat_hi":
            case "seat_pass_heat_lo":
            case "wheel_on": return "VENTILATIONHEATING";
            case "win_open": return "OPENWINDOW";
            case "win_close": return "CLOSEWINDOW";
            case "trunk_open": return "OPENTRUNK";
            case "trunk_close": return "CLOSETRUNK";
            case "hazard": return "FLASHLIGHTNOWHISTLE";
            case "find": return "FINDCAR";
            default: return null;
        }
    }

    private static String macroLabel(String act) {
        switch (act) {
            case "unlock": return "잠금 해제";
            case "lock": return "잠금";
            case "air_on": return "공조 켜기";
            case "air_off": return "공조 끄기";
            case "seat_driver_heat_hi": return "운전석 열선 강";
            case "seat_driver_heat_lo": return "운전석 열선 약";
            case "seat_pass_heat_hi": return "조수석 열선 강";
            case "seat_pass_heat_lo": return "조수석 열선 약";
            case "wheel_on": return "핸들 열선";
            case "win_open": return "창문 환기";
            case "win_close": return "창문 닫기";
            case "trunk_open": return "트렁크 열기";
            case "trunk_close": return "트렁크 닫기";
            case "hazard": return "비상등";
            case "find": return "차 찾기";
            default: return act;
        }
    }

    private static Map<String, Object> macroParams(Context c, String act) {
        switch (act) {
            case "air_on": return climateParams(c);
            case "seat_driver_heat_hi": return seatParams("1", 0);
            case "seat_driver_heat_lo": return seatParams("1", 1);
            case "seat_pass_heat_hi": return seatParams("2", 0);
            case "seat_pass_heat_lo": return seatParams("2", 1);
            case "wheel_on": {
                Map<String, Object> p = seatParams("5", -1);
                p.put("chairType", "5");
                p.put("steeringWheelHeatState", 1);
                return p;
            }
            default: return null;
        }
    }

    private static Map<String, Object> climateParams(Context c) {
        int scale = Prefs.climateTemp(c) - 14;
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("mainSettingTemp", scale);
        p.put("copilotSettingTemp", scale);
        p.put("cycleMode", Prefs.climateCycle(c));
        p.put("timeSpan", Prefs.climateDuration(c));
        p.put("remoteMode", 4);
        p.put("airAccuracy", 1);
        p.put("airConditioningMode", 1);
        p.put("airSet", null);
        return p;
    }

    private static Map<String, Object> seatParams(String chair, int which) {
        int mainHeat = 3, mainVent = 3, copHeat = 3, copVent = 3;
        switch (which) {
            case 0: case 1: case 2:
                if ("1".equals(chair)) { mainHeat = which == 0 ? 1 : (which == 1 ? 2 : 3); mainVent = 3; }
                else if ("2".equals(chair)) { copHeat = which == 0 ? 1 : (which == 1 ? 2 : 3); copVent = 3; }
                break;
            default:
                if ("1".equals(chair)) { mainVent = which == 3 ? 2 : 1; mainHeat = 3; }
                else if ("2".equals(chair)) { copVent = which == 3 ? 2 : 1; copHeat = 3; }
        }
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("chairType", chair);
        p.put("remoteMode", 1);
        p.put("mainHeat", mainHeat);
        p.put("mainVentilation", mainVent);
        p.put("copilotHeat", copHeat);
        p.put("copilotVentilation", copVent);
        p.put("lrSeatHeatState", 3);
        p.put("lrSeatVentilationState", 3);
        p.put("lrThirdHeatState", 0);
        p.put("lrThirdVentilationState", 0);
        p.put("rrSeatHeatState", 3);
        p.put("rrSeatVentilationState", 3);
        p.put("rrThirdHeatState", 0);
        p.put("rrThirdVentilationState", 0);
        p.put("steeringWheelHeatState", 3);
        return p;
    }

    private static int soundFor(String actionId) {
        switch (actionId) {
            case "depart": return R.raw.snd_ok;
            case "unlock": return R.raw.snd_unlock;
            case "lock": case "depart_cancel": return R.raw.snd_lock;
            case "air_on": return R.raw.snd_air_on;
            case "air_off": return R.raw.snd_air_off;
            default: return R.raw.snd_ok;
        }
    }

    private static void toast(Context c, String text) {
        final Context app = c.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(
                () -> Toast.makeText(app, text, Toast.LENGTH_LONG).show());
    }

    private static void succeed(Context c, String text, int soundRes) {
        ok.set(true);
        DiagLog.log(c, "btn", "ok: " + text);
        ProximityService.showResult(text);
        ProximityService.announceCommand(c, text, soundRes);
        toast(c, text);
    }

    private static void failWithSound(Context c, String text, int soundRes) {
        DiagLog.log(c, "btn", "unknown: " + text);
        ProximityService.showResult(text);
        ProximityService.announceCommand(c, text, soundRes);
        toast(c, text);
    }

    private static void fail(Context c, String text) {
        DiagLog.log(c, "btn", "fail: " + text);
        ProximityService.showResult(text);
        ProximityService.announceCommand(c, text, R.raw.snd_fail);
        toast(c, text);
    }
}
