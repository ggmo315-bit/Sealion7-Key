package com.gmkim.sealionremote;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Minimal BYD overseas cloud API client, ported from pyBYD (jkaberg/pyBYD).
 * Synchronous; call from a background thread.
 */
public class BydApi {

    public static final String DEFAULT_BASE_URL = "https://dilinkappoversea-kr.byd.auto";

    public static class ApiException extends Exception {
        public final String code;
        public final String endpoint;

        public ApiException(String message, String code, String endpoint) {
            super(message);
            this.code = code;
            this.endpoint = endpoint == null ? "" : endpoint;
        }
    }

    /** Callback interface for re-auth retries. */
    private interface Call<T> {
        T run() throws Exception;
    }

    // ---- config ----
    public String baseUrl = DEFAULT_BASE_URL;
    public String countryCode = "KR";
    public String language = "ko";
    public String timeZone = "Asia/Seoul";
    public String appVersion = "3.6.0";
    public String appInnerVersion = "363";
    public String softType = "0";
    public String tboxVersion = "3";
    public String isAuto = "1";
    public String identifierType = "0";

    // ---- device profile ----
    public String ostype = "and";
    public String imei = "BANGCLE01234";
    public String mac = "00:00:00:00:00:00";
    public String model = "POCO F1";
    public String sdk = "35";
    public String mod = "Xiaomi";
    public String mobileBrand = "XIAOMI";
    public String mobileModel = "POCO F1";
    public String deviceType = "0";
    public String networkType = "wifi";
    public String osType = "15";
    public String osVersion = "35";

    private static final String USER_AGENT = "okhttp/4.12.0";
    private static final List<String> SESSION_EXPIRED_CODES = Arrays.asList("1002", "1011", "3001", "3003");
    private static final String CODE_TIME_DIFF = "1003";
    private static final String CODE_TOKEN_REFRESH = "1030";
    private static final String CODE_BUSY = "1008";
    private static final long SESSION_RECOVERY_COOLDOWN_MS = 60000L;
    private static final long SESSION_TTL_MS = 12L * 3600L * 1000L;
    private static final long BUSY_PROBE_COOLDOWN_MS = 60L * 1000L;
    private static final long BUSY_REAUTH_COOLDOWN_MS = 600L * 1000L;
    private static final List<String> PIN_ERROR_CODES = Arrays.asList("5005", "5006", "5011");

    private static final String CODE_BAD_LOGIN = "3002";
    /** Fingerprint of the last credentials the server refused (3002); shared by every instance. */
    private static volatile String rejectedLogin;

    private String username;
    private String password;
    private String imeiMd5;
    private String userId, signToken, encryToken, refreshToken;
    private long sessionCreatedAt;
    private long serverTimeOffsetMs;
    private long lastRecoveryLoginAt = 0;
    private long lastBusyProbeAt = 0;
    private long lastBusyReauthAt = 0;
    private final Map<String, Boolean> guestVins = new HashMap<>();
    private boolean commandsEnabled;

    public BydApi(String username, String password) {
        this.username = username;
        this.password = password;
        this.imeiMd5 = Crypto.md5Hex(username);
    }

    private boolean hasTokens() {
        return sessionCreatedAt > 0 && userId != null && !userId.isEmpty()
                && signToken != null && !signToken.isEmpty()
                && encryToken != null && !encryToken.isEmpty();
    }

    public boolean isLoggedIn() {
        return hasTokens();
    }

    private boolean sessionExpiredByTtl() {
        return hasTokens() && System.currentTimeMillis() - sessionCreatedAt > SESSION_TTL_MS;
    }

    /** Refresh tokens via /app/token/refresh; returns false when not possible. */
    private boolean refreshTokens() {
        if (refreshToken == null || refreshToken.isEmpty()) return false;
        try {
            long now = nowMs();
            Map<String, Object> inner = innerBase(now, null, null);
            inner.put("refreshToken", refreshToken);
            Object out = postToken("/app/token/refresh", inner, now, null);
            if (!(out instanceof Map)) return false;
            Map<?, ?> m = (Map<?, ?>) out;
            Object nt = m.get("newTokens");
            Map<?, ?> t = (nt instanceof Map) ? (Map<?, ?>) nt : m;
            String st = s(t.get("signToken"));
            String et = s(t.get("encryToken"));
            if (st.isEmpty() || et.isEmpty()) return false;
            signToken = st;
            encryToken = et;
            String rt = s(t.get("refreshToken"));
            if (!rt.isEmpty()) refreshToken = rt;
            String uid = s(t.get("userId"));
            if (!uid.isEmpty()) userId = uid;
            sessionCreatedAt = System.currentTimeMillis();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Refresh the token pair when possible, otherwise do a full login. */
    private void refreshOrRelogin() throws Exception {
        if (refreshTokens()) return;
        login();
    }

    public boolean commandsEnabled() {
        return commandsEnabled;
    }

    // ------------------------------------------------------------------
    // HTTP
    // ------------------------------------------------------------------

    private Map<String, Object> postEnvelope(String endpoint, Map<String, Object> outer) throws Exception {
        String encoded = Bangcle.encodeEnvelope(Json.encode(outer));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("request", encoded);
        byte[] payload = Json.encode(body).getBytes(StandardCharsets.UTF_8);

        HttpURLConnection conn = (HttpURLConnection) new URL(baseUrl + endpoint).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(18000);
        conn.setDoOutput(true);
        conn.setRequestProperty("accept-encoding", "identity");
        conn.setRequestProperty("content-type", "application/json; charset=UTF-8");
        conn.setRequestProperty("user-agent", USER_AGENT);
        OutputStream os = conn.getOutputStream();
        os.write(payload);
        os.close();

        int status = conn.getResponseCode();
        syncClockFromDateHeader(conn.getHeaderField("Date"));
        InputStream is = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            BufferedReader r = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
        }
        String text = sb.toString();
        conn.disconnect();
        if (status != 200) {
            throw new ApiException("HTTP " + status + " from " + endpoint, "http_" + status, endpoint);
        }
        Object parsed = Json.parse(text);
        if (!(parsed instanceof Map)) {
            throw new ApiException("Invalid JSON from " + endpoint, "invalid_json", endpoint);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) parsed;
        Object resp = m.get("response");
        if (!(resp instanceof String) || ((String) resp).trim().isEmpty()) {
            throw new ApiException("Missing response field from " + endpoint, "invalid_response", endpoint);
        }
        String decoded = Bangcle.decodeEnvelope((String) resp).trim();
        if (decoded.startsWith("F{") || decoded.startsWith("F[")) decoded = decoded.substring(1);
        Object out = Json.parse(decoded);
        if (!(out instanceof Map)) {
            throw new ApiException("Unexpected payload from " + endpoint, "invalid_payload", endpoint);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) out;
        return result;
    }

    private void syncClockFromDateHeader(String date) {
        if (date == null) return;
        try {
            SimpleDateFormat f = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            long serverMs = f.parse(date).getTime();
            long drift = serverMs - System.currentTimeMillis();
            if (Math.abs(drift) > 30000L) serverTimeOffsetMs = drift;
            else serverTimeOffsetMs = 0;
        } catch (Exception ignored) {
        }
    }

    private long nowMs() {
        return System.currentTimeMillis() + serverTimeOffsetMs;
    }

    // ------------------------------------------------------------------
    // Auth
    // ------------------------------------------------------------------

    /** Allow one more try with refused credentials; call only when the user presses login. */
    public static void clearRejectedLogin() {
        rejectedLogin = null;
    }

    public static boolean isPinError(ApiException e) {
        return PIN_ERROR_CODES.contains(e.code);
    }

    public void login() throws Exception {
        // Repeating a refused password from the background refresh can lock the BYD
        // account, so refused credentials are never sent again automatically.
        String fingerprint = Crypto.md5Hex(baseUrl + "\n" + username + "\n" + password);
        if (fingerprint.equals(rejectedLogin)) {
            throw new ApiException("이메일 또는 비밀번호가 맞지 않아요. 앱에서 다시 로그인해 주세요",
                    CODE_BAD_LOGIN, "/app/account/login");
        }
        for (int attempt = 0; attempt < 2; attempt++) {
            Map<String, Object> resp = loginRequest();
            String code = s(resp.get("code"));
            if (code.equals(CODE_TIME_DIFF) && attempt == 0) continue;
            if (!code.equals("0")) {
                if (code.equals(CODE_BAD_LOGIN)) rejectedLogin = fingerprint;
                throw new ApiException("Login failed: code=" + code + " message=" + s(resp.get("message")),
                        code, "/app/account/login");
            }
            String respondData = s(resp.get("respondData"));
            if (respondData.isEmpty()) {
                throw new ApiException("Login response missing respondData", "no_respond", "/app/account/login");
            }
            String plain = Crypto.aesDecryptUtf8(respondData, Crypto.pwdLoginKey(password));
            Object innerObj = Json.parse(plain);
            if (!(innerObj instanceof Map)) throw new ApiException("Login payload invalid", "invalid", "/app/account/login");
            @SuppressWarnings("unchecked")
            Map<String, Object> inner = (Map<String, Object>) innerObj;
            Object tokenObj = inner.get("token");
            if (!(tokenObj instanceof Map)) throw new ApiException("Login token missing", "no_token", "/app/account/login");
            @SuppressWarnings("unchecked")
            Map<String, Object> token = (Map<String, Object>) tokenObj;
            userId = s(token.get("userId"));
            signToken = s(token.get("signToken"));
            encryToken = s(token.get("encryToken"));
            refreshToken = s(token.get("refreshToken"));
            if (refreshToken.isEmpty()) {
                Object nt = inner.get("newTokens");
                if (nt instanceof Map) refreshToken = s(((Map<?, ?>) nt).get("refreshToken"));
            }
            if (userId.isEmpty() || signToken.isEmpty() || encryToken.isEmpty()) {
                throw new ApiException("Login response missing token fields", "no_token", "/app/account/login");
            }
            sessionCreatedAt = System.currentTimeMillis();
            return;
        }
    }

    private Map<String, Object> loginRequest() throws Exception {
        long now = nowMs();
        String ts = String.valueOf(now);
        String random = Crypto.randomHex(16);

        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("agreeStatus", "0");
        inner.put("agreementType", "[1,2]");
        inner.put("appInnerVersion", appInnerVersion);
        inner.put("appVersion", appVersion);
        inner.put("deviceName", mobileBrand + mobileModel);
        inner.put("deviceType", deviceType);
        inner.put("imeiMD5", imeiMd5);
        inner.put("isAuto", isAuto);
        inner.put("mobileBrand", mobileBrand);
        inner.put("mobileModel", mobileModel);
        inner.put("networkType", networkType);
        inner.put("osType", osType);
        inner.put("osVersion", osVersion);
        inner.put("random", random);
        inner.put("softType", softType);
        inner.put("timeStamp", ts);
        inner.put("timeZone", timeZone);

        String encryData = Crypto.aesEncryptHex(Json.encode(inner), Crypto.pwdLoginKey(password));

        Map<String, Object> signFields = new LinkedHashMap<>(inner);
        signFields.put("countryCode", countryCode);
        signFields.put("functionType", "pwdLogin");
        signFields.put("identifier", username);
        signFields.put("identifierType", identifierType);
        signFields.put("language", language);
        signFields.put("reqTimestamp", ts);
        String sign = Crypto.sha1Mixed(Crypto.buildSignString(signFields, Crypto.md5Hex(password)));

        Map<String, Object> outer = new LinkedHashMap<>();
        outer.put("countryCode", countryCode);
        outer.put("encryData", encryData);
        outer.put("functionType", "pwdLogin");
        outer.put("identifier", username);
        outer.put("identifierType", identifierType);
        outer.put("imeiMD5", imeiMd5);
        outer.put("isAuto", isAuto);
        outer.put("language", language);
        outer.put("reqTimestamp", ts);
        outer.put("sign", sign);
        outer.put("signKey", password);
        outer.put("ostype", ostype);
        outer.put("imei", imei);
        outer.put("mac", mac);
        outer.put("model", model);
        outer.put("sdk", sdk);
        outer.put("mod", mod);
        outer.put("serviceTime", String.valueOf(System.currentTimeMillis()));
        outer.put("checkcode", Crypto.computeCheckcode(outer));
        return postEnvelope("/app/account/login", outer);
    }

    private String contentKey() {
        return Crypto.md5Hex(encryToken);
    }

    private String signKey() {
        return Crypto.md5Hex(signToken);
    }

    private Map<String, Object> buildTokenOuter(Map<String, Object> inner, long now, String userType) {
        String ts = String.valueOf(now);
        String ck = contentKey();
        String sk = signKey();
        String encryData = Crypto.aesEncryptHex(Json.encode(inner), ck);

        Map<String, Object> signFields = new LinkedHashMap<>(inner);
        signFields.put("countryCode", countryCode);
        signFields.put("identifier", userId);
        signFields.put("imeiMD5", imeiMd5);
        signFields.put("language", language);
        signFields.put("reqTimestamp", ts);
        if (userType != null) signFields.put("userType", userType);
        String sign = Crypto.sha1Mixed(Crypto.buildSignString(signFields, sk));

        Map<String, Object> outer = new LinkedHashMap<>();
        outer.put("countryCode", countryCode);
        outer.put("encryData", encryData);
        outer.put("identifier", userId);
        outer.put("imeiMD5", imeiMd5);
        outer.put("language", language);
        outer.put("reqTimestamp", ts);
        outer.put("sign", sign);
        outer.put("ostype", ostype);
        outer.put("imei", imei);
        outer.put("mac", mac);
        outer.put("model", model);
        outer.put("sdk", sdk);
        outer.put("mod", mod);
        outer.put("serviceTime", String.valueOf(System.currentTimeMillis()));
        if (userType != null) outer.put("userType", userType);
        outer.put("checkcode", Crypto.computeCheckcode(outer));
        return outer;
    }

    private Object postToken(String endpoint, Map<String, Object> inner, long now, String userType)
            throws Exception {
        Map<String, Object> outer = buildTokenOuter(inner, now, userType);
        Map<String, Object> resp = postEnvelope(endpoint, outer);
        String code = s(resp.get("code"));
        if (!code.equals("0")) {
            String msg = s(resp.get("message"));
            if (msg.isEmpty()) msg = s(resp.get("msg"));
            throw new ApiException(endpoint + " failed: code=" + code + " message=" + msg, code, endpoint);
        }
        String rd = s(resp.get("respondData"));
        if (rd.isEmpty()) return null;
        String plain = Crypto.aesDecryptUtf8(rd, contentKey());
        if (plain.trim().isEmpty()) return null;
        return Json.parse(plain);
    }

    /** Base inner payload for most endpoints. */
    private Map<String, Object> innerBase(long now, String vin, String requestSerial) {
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("deviceType", deviceType);
        inner.put("imeiMD5", imeiMd5);
        inner.put("networkType", networkType);
        inner.put("random", Crypto.randomHex(16));
        inner.put("timeStamp", String.valueOf(now));
        inner.put("version", appInnerVersion);
        if (vin != null) inner.put("vin", vin);
        if (requestSerial != null) inner.put("requestSerial", requestSerial);
        return inner;
    }

    private Object authed(String endpoint, Map<String, Object> inner, String userType,
                          boolean vehicleEndpoint, String vin) throws Exception {
        if (!hasTokens()) {
            login();
        } else if (sessionExpiredByTtl()) {
            // After a long time the server-side session is dead; refresh tokens
            // (or re-login) before the request so buttons don't fail with 1008.
            refreshOrRelogin();
        }
        try {
            return postTokenWithUserType(endpoint, inner, userType, vehicleEndpoint, vin);
        } catch (ApiException e) {
            if (SESSION_EXPIRED_CODES.contains(e.code) || CODE_TOKEN_REFRESH.equals(e.code)) {
                try {
                    refreshOrRelogin();
                    Map<String, Object> fresh = freshInner(inner);
                    return postTokenWithUserType(endpoint, fresh, userType, vehicleEndpoint, vin);
                } catch (ApiException e2) {
                    if (SESSION_EXPIRED_CODES.contains(e2.code) || CODE_TOKEN_REFRESH.equals(e2.code)
                            || CODE_BUSY.equals(e2.code)) {
                        // Token refresh may return tokens the server still rejects; fall back to full login.
                        login();
                        return postTokenWithUserType(endpoint, freshInner(inner), userType, vehicleEndpoint, vin);
                    }
                    throw e2;
                }
            }
            if (e.code.equals(CODE_TIME_DIFF)) {
                serverOffsetRetry();
                Map<String, Object> fresh = freshInner(inner);
                return postTokenWithUserType(endpoint, fresh, userType, vehicleEndpoint, vin);
            }
            // 1008 can mean an invalidated session (also on the control trigger).
            // Probe the account endpoint to distinguish a dead session from genuine
            // busyness (pyBYD #104); a dead session is recovered and the request is
            // retried once, a genuinely busy server is surfaced unchanged.
            if (e.code.equals(CODE_BUSY) && recoverBusySession()) {
                Map<String, Object> fresh = freshInner(inner);
                return postTokenWithUserType(endpoint, fresh, userType, vehicleEndpoint, vin);
            }
            throw e;
        }
    }

    private void serverOffsetRetry() {
        serverTimeOffsetMs += 0;
    }

    /**
     * Probe whether a 1008 on a read endpoint means the session is dead.
     * Returns true only when the session was recovered and the caller can retry.
     */
    private boolean recoverBusySession() {
        long now = System.currentTimeMillis();
        if (now - lastBusyReauthAt < BUSY_REAUTH_COOLDOWN_MS) return false;
        if (now - lastBusyProbeAt < BUSY_PROBE_COOLDOWN_MS) return false;
        lastBusyProbeAt = now;
        try {
            long t = nowMs();
            Map<String, Object> inner = innerBase(t, null, null);
            postToken("/app/account/getAllListByUserId", inner, t, null);
            // Account call worked: the session is alive, 1008 is genuine busyness.
            return false;
        } catch (ApiException pe) {
            if (SESSION_EXPIRED_CODES.contains(pe.code) || CODE_TOKEN_REFRESH.equals(pe.code)
                    || CODE_BUSY.equals(pe.code)) {
                lastBusyReauthAt = now;
                try {
                    refreshOrRelogin();
                    return true;
                } catch (Exception ex) {
                    return false;
                }
            }
            return false;
        } catch (Exception pe) {
            return false;
        }
    }

    /** Recover a session while polling results (read-only; the command is not re-sent). */
    private boolean recoverSessionForPoll() {
        try {
            refreshOrRelogin();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private Map<String, Object> freshInner(Map<String, Object> inner) {
        Map<String, Object> copy = new LinkedHashMap<>(inner);
        long now = nowMs();
        copy.put("random", Crypto.randomHex(16));
        copy.put("timeStamp", String.valueOf(now));
        return copy;
    }

    private Object postTokenWithUserType(String endpoint, Map<String, Object> inner, String userType,
                                         boolean vehicleEndpoint, String vin) throws Exception {
        long now = nowMs();
        if (!vehicleEndpoint) {
            return postToken(endpoint, inner, now, null);
        }
        // owner default "0"; flip on the "wrong userType" code
        boolean guest = vin != null && guestVins.containsKey(vin) && guestVins.get(vin);
        String ut = userType != null ? userType : (guest ? "1" : "0");
        try {
            return postToken(endpoint, withTimeStamp(inner, now), now, ut);
        } catch (ApiException first) {
            String wrong = guest ? "8003" : "1001";
            if (!first.code.equals(wrong)) throw first;
            String alt = guest ? "0" : "1";
            long retryNow = nowMs();
            Map<String, Object> retryInner = freshInner(inner);
            try {
                Object out = postToken(endpoint, withTimeStamp(retryInner, retryNow), retryNow, alt);
                // Only a successful retry confirms the role; failures prove nothing.
                if (vin != null) guestVins.put(vin, !guest);
                return out;
            } catch (ApiException second) {
                // The alternative role was refused with its own "wrong userType" code:
                // both were rejected, so keep the original error and cache nothing.
                String refusedAlt = guest ? "1001" : "8003";
                if (second.code.equals(refusedAlt)) throw first;
                throw second;
            }
        }
    }

    private Map<String, Object> withTimeStamp(Map<String, Object> inner, long now) {
        Map<String, Object> copy = new LinkedHashMap<>(inner);
        copy.put("timeStamp", String.valueOf(now));
        return copy;
    }

    // ------------------------------------------------------------------
    // Endpoints
    // ------------------------------------------------------------------

    public List<Map<String, Object>> getVehicles() throws Exception {
        Map<String, Object> inner = innerBase(nowMs(), null, null);
        Object res = authed("/app/account/getAllListByUserId", inner, null, false, null);
        List<Map<String, Object>> out = new ArrayList<>();
        if (res instanceof List) {
            for (Object o : (List<?>) res) {
                if (o instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> m = (Map<String, Object>) o;
                    out.add(m);
                    String vin = s(m.get("vin"));
                    if (!vin.isEmpty()) {
                        Object empower = m.get("empowerId");
                        boolean shared = (empower != null && !s(empower).equals("0") && !s(empower).isEmpty())
                                || truthy(m.get("isShared"));
                        guestVins.put(vin, shared);
                    }
                }
            }
        }
        return out;
    }

    private static boolean truthy(Object o) {
        if (o instanceof Boolean) return (Boolean) o;
        if (o instanceof Number) return ((Number) o).intValue() != 0;
        String v = s(o).toLowerCase(Locale.US);
        return v.equals("true") || v.equals("1");
    }

    /** Set to make a running status poll give up early, so a waiting command can go out. */
    public volatile boolean skipPoll = false;

    /** Trigger + poll realtime data. Returns the raw vehicleInfo map. */
    public Map<String, Object> realtime(String vin, String energyType) throws Exception {
        long now = nowMs();
        Map<String, Object> triggerInner = innerBase(now, vin, null);
        triggerInner.put("energyType", normalizeEnergy(energyType));
        triggerInner.put("tboxVersion", tboxVersion);
        Object triggerRes = authed("/vehicleInfo/vehicle/vehicleRealTimeRequest", triggerInner, null, true, vin);
        Map<String, Object> latest = asMap(triggerRes);
        if (isRealtimeReady(latest)) return latest;
        String serial = s(latest.get("requestSerial"));
        if (serial.isEmpty()) return latest;
        for (int i = 0; i < 6; i++) {
            if (skipPoll) return latest;
            Thread.sleep(1200);
            if (skipPoll) return latest;
            Map<String, Object> pollInner = innerBase(nowMs(), vin, serial);
            pollInner.put("energyType", normalizeEnergy(energyType));
            pollInner.put("tboxVersion", tboxVersion);
            try {
                Object pr = authed("/vehicleInfo/vehicle/vehicleRealTimeResult", pollInner, null, true, vin);
                Map<String, Object> pm = asMap(pr);
                if (!pm.isEmpty()) latest = pm;
                String ps = s(latest.get("requestSerial"));
                if (!ps.isEmpty()) serial = ps;
            } catch (ApiException e) {
                // code 6051 etc: data unavailable; keep polling until attempts exhausted
            }
            if (isRealtimeReady(latest)) return latest;
        }
        return latest;
    }

    public static boolean isRealtimeReady(Map<String, Object> m) {
        if (m == null || m.isEmpty()) return false;
        String online = s(m.get("onlineState"));
        if (online.equals("0")) return false;
        String[] tires = {"leftFrontTirepressure", "rightFrontTirepressure",
                "leftRearTirepressure", "rightRearTirepressure"};
        for (String t : tires) {
            try {
                if (Double.parseDouble(s(m.get(t)).isEmpty() ? "0" : s(m.get(t))) > 0) return true;
            } catch (NumberFormatException ignored) {
            }
        }
        try {
            if (Long.parseLong(s(m.get("time"))) > 0) return true;
        } catch (NumberFormatException ignored) {
        }
        try {
            if (Double.parseDouble(s(m.get("enduranceMileage"))) > 0) return true;
        } catch (NumberFormatException ignored) {
        }
        return false;
    }

    /** Trigger + poll GPS info. Returns the flattened map (latitude, longitude, ...). */
    public Map<String, Object> gps(String vin) throws Exception {
        Map<String, Object> triggerInner = innerBase(nowMs(), vin, null);
        Object tr = authed("/control/getGpsInfo", triggerInner, null, true, vin);
        Map<String, Object> latest = flattenGps(asMap(tr));
        if (isGpsReady(latest)) return latest;
        String serial = s(latest.get("requestSerial"));
        if (serial.isEmpty()) return latest;
        for (int i = 0; i < 6; i++) {
            Thread.sleep(1200);
            Map<String, Object> pollInner = innerBase(nowMs(), vin, serial);
            try {
                Object pr = authed("/control/getGpsInfoResult", pollInner, null, true, vin);
                Map<String, Object> pm = flattenGps(asMap(pr));
                if (!pm.isEmpty()) latest = pm;
                String ps = s(latest.get("requestSerial"));
                if (!ps.isEmpty()) serial = ps;
            } catch (ApiException e) {
                if (e.code.equals("6051")) return latest; // no fix
                if (e.code.equals("8002")) throw e;
            }
            if (isGpsReady(latest)) return latest;
        }
        return latest;
    }

    /** Merge the nested "data" object the GPS endpoint wraps coordinates in (pyBYD GpsInfo). */
    @SuppressWarnings("unchecked")
    static Map<String, Object> flattenGps(Map<String, Object> m) {
        if (m == null) return new LinkedHashMap<>();
        Object data = m.get("data");
        Map<String, Object> nested = null;
        if (data instanceof Map) {
            nested = (Map<String, Object>) data;
        } else if (data instanceof String && ((String) data).trim().startsWith("{")) {
            try {
                Object parsed = Json.parse((String) data);
                if (parsed instanceof Map) nested = (Map<String, Object>) parsed;
            } catch (Exception ignored) {
            }
        }
        if (nested == null) return m;
        Map<String, Object> merged = new LinkedHashMap<>(m);
        merged.putAll(nested);
        return merged;
    }

    public static boolean isGpsReady(Map<String, Object> m) {
        if (m == null || m.isEmpty()) return false;
        Map<String, Object> f = flattenGps(m);
        if (f.size() == 1 && f.containsKey("requestSerial")) return false;
        String res = s(f.get("res"));
        if (!res.isEmpty()) return !res.equals("1");
        double lat = dbl(f.get("latitude"));
        double lon = dbl(f.get("longitude"));
        return !Double.isNaN(lat) && !Double.isNaN(lon);
    }

    /** Verify the control PIN hash (uppercase MD5 hex). Enables commands on success. */
    public void verifyControlPassword(String vin, String pinHash) throws Exception {
        Map<String, Object> inner = innerBase(nowMs(), vin, null);
        inner.put("commandPwd", pinHash);
        inner.put("functionType", "remoteControl");
        try {
            authed("/vehicle/vehicleswitch/verifyControlPassword", inner, null, false, vin);
        } catch (ApiException e) {
            if (PIN_ERROR_CODES.contains(e.code)) throw e;
            throw e;
        }
        commandsEnabled = true;
    }

    public static class CommandResult {
        public boolean success;
        /** True when the command was sent but its result could not be confirmed. */
        public boolean unknown;
        public String message;
        public String raw;
    }

    private static final long[] COMMAND_POLL_DELAYS_MS = {1000, 500, 500, 2000, 2000, 2000, 5000, 5000, 5000, 10000};

    /**
     * Send a remote control command and poll until terminal state.
     *
     * @param commandType e.g. "LOCKDOOR", "OPENDOOR", "OPENAIR", "CLOSEAIR",
     *                    "FINDCAR", "FLASHLIGHTNOWHISTLE", "CLOSEWINDOW",
     *                    "OPENWINDOW", "OPENTRUNK", "CLOSETRUNK"
     * @param params      optional controlParamsMap (may be null)
     * @param pinHash     uppercase MD5 hex of the 6-digit control PIN
     */
    public CommandResult command(String vin, String commandType, Map<String, Object> params, String pinHash)
            throws Exception {
        // Phase 1: trigger
        Map<String, Object> trigger = innerCommand(vin, commandType, params, pinHash, null);
        Map<String, Object> result = null;
        String serial = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            try {
                Object tr = authed("/control/remoteControl", trigger, null, true, vin);
                result = asMap(tr);
                break;
            } catch (ApiException e) {
                if (e.code.equals("6024") && attempt < 3) {
                    Thread.sleep(5000);
                    trigger = freshInner(trigger);
                    continue;
                }
                throw e;
            }
        }
        if (result == null) throw new ApiException("remoteControl failed", "no_result", "/control/remoteControl");
        serial = s(result.get("requestSerial"));

        CommandResult cr = new CommandResult();
        cr.raw = Json.encode(result);
        if (isControlReady(result)) return interpret(result, cr);
        if (serial.isEmpty()) {
            cr.success = false;
            cr.message = "차량 응답이 없어요";
            return cr;
        }
        // Phase 2: poll. Never re-send the trigger here: a session error while
        // polling leaves the command outcome unknown, it does not mean "not sent".
        Map<String, Object> latest = result;
        boolean terminal = false;
        boolean outcomeUnknown = false;
        boolean recovered = false;
        int networkErrors = 0;
        for (int i = 0; i < COMMAND_POLL_DELAYS_MS.length; i++) {
            Thread.sleep(COMMAND_POLL_DELAYS_MS[i]);
            Map<String, Object> pollInner = innerCommand(vin, commandType, null, pinHash, serial);
            try {
                Object pr = authed("/control/remoteControlResult", pollInner, null, true, vin);
                networkErrors = 0;
                Map<String, Object> pm = asMap(pr);
                if (!pm.isEmpty()) latest = pm;
                String ps = s(latest.get("requestSerial"));
                if (!ps.isEmpty()) serial = ps;
            } catch (IOException e) {
                // The command was already sent: a dropped connection here means
                // "result unknown", not "failed". Keep polling, but not forever.
                if (++networkErrors >= 3) {
                    outcomeUnknown = true;
                    break;
                }
            } catch (ApiException e) {
                if (SESSION_EXPIRED_CODES.contains(e.code) || CODE_TOKEN_REFRESH.equals(e.code)
                        || CODE_BUSY.equals(e.code)) {
                    if (!recovered && recoverSessionForPoll()) {
                        recovered = true;
                        continue;
                    }
                    outcomeUnknown = true;
                    break;
                }
                // ignore other transient polling errors
            }
            if (isControlReady(latest)) {
                terminal = true;
                break;
            }
        }
        cr.raw = Json.encode(latest);
        if (!terminal && networkErrors > 0) outcomeUnknown = true;
        if (outcomeUnknown || !terminal) {
            cr.success = false;
            cr.message = outcomeUnknown
                    ? "명령은 보냈지만 결과를 확인하지 못했어요"
                    : "차량이 응답하지 않아요 (잠자기 상태일 수 있어요)";
            if (outcomeUnknown) cr.unknown = true;
            return cr;
        }
        return interpret(latest, cr);
    }

    private Map<String, Object> innerCommand(String vin, String commandType, Map<String, Object> params,
                                             String pinHash, String serial) {
        Map<String, Object> inner = innerBase(nowMs(), vin, serial);
        inner.put("commandPwd", pinHash);
        inner.put("commandType", commandType);
        if (params != null) {
            // controlParamsMap is serialized with sorted keys
            java.util.TreeMap<String, Object> sorted = new java.util.TreeMap<>(params);
            inner.put("controlParamsMap", Json.encode(sorted));
        }
        return inner;
    }

    public static final int CTRL_PENDING = 0;
    public static final int CTRL_SUCCESS = 1;
    public static final int CTRL_FAILURE = 2;
    public static final int CTRL_UNKNOWN = 3;

    /**
     * Single parser for remote control status maps, shared by polling and by
     * result interpretation so both always agree.
     */
    public static int controlStatus(Map<String, Object> m) {
        if (m == null || m.isEmpty()) return CTRL_PENDING;
        String cs = s(m.get("controlState"));
        if (!cs.isEmpty()) {
            if (cs.equals("0")) return CTRL_PENDING;
            return cs.equals("1") ? CTRL_SUCCESS : CTRL_FAILURE;
        }
        String res = s(m.get("res"));
        if (!res.isEmpty()) {
            long r = lng(res);
            if (r == Long.MIN_VALUE) return CTRL_UNKNOWN;
            if (r == 1) return CTRL_PENDING;
            if (r == 2 || r == 4) return CTRL_SUCCESS;
            return CTRL_FAILURE;
        }
        // "result" only (no controlState/res) stops polling but proves nothing either way.
        if (m.containsKey("result")) return CTRL_UNKNOWN;
        return CTRL_PENDING;
    }

    public static boolean isControlReady(Map<String, Object> m) {
        return controlStatus(m) != CTRL_PENDING;
    }

    private CommandResult interpret(Map<String, Object> m, CommandResult cr) {
        int st = controlStatus(m);
        if (st == CTRL_SUCCESS) {
            cr.success = true;
            return cr;
        }
        cr.success = false;
        if (st == CTRL_UNKNOWN) {
            cr.unknown = true;
            cr.message = "결과를 확인하지 못했어요";
            return cr;
        }
        String msg = s(m.get("message"));
        if (msg.isEmpty()) msg = s(m.get("msg"));
        cr.message = msg.isEmpty() ? "차량이 명령을 거부했어요" : msg;
        return cr;
    }

    /** Normalise an energyType coming from the vehicle list; unknown → "0" (EV, this app's car). */
    public static String normalizeEnergy(String et) {
        if (et == null || et.isEmpty() || et.equals("--") || et.equals("-1")) return "0";
        return et;
    }

    public static String describeError(ApiException e) {
        String code = e.code == null ? "" : e.code;
        if (code.startsWith("http_")) return "서버 연결 오류 (" + code.substring(5) + ")";
        if (code.equals(CODE_BAD_LOGIN)) return "이메일 또는 비밀번호가 맞지 않아요 (3002). 여러 번 틀리면 계정이 잠길 수 있어요";
        if (code.equals("1033")) return "BYD 서버가 일시적으로 거절했어요 (1033). 잠시 후 다시 시도해 주세요";
        if (code.equals("1001")) return "지원하지 않거나 권한이 없어요";
        if (code.equals("1008")) return "서버가 바쁘거나 세션이 만료됐어요. 잠시 후 다시 시도해 주세요";
        if (code.equals("6002")) return "차량이 깨어나지 않아요";
        if (code.equals("6024")) return "이전 명령 처리 중이에요";
        if (code.equals("5005") || code.equals("5006") || code.equals("5011")) return "제어 PIN이 맞지 않아요";
        String msg = e.getMessage() == null ? "" : e.getMessage();
        return msg.isEmpty() ? ("오류 " + code) : (msg + " (" + code + ")");
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        if (o instanceof Map) return (Map<String, Object>) o;
        return new LinkedHashMap<>();
    }

    public static String s(Object o) {
        if (o == null) return "";
        if (o instanceof Double) {
            double d = (Double) o;
            if (d == Math.floor(d) && !Double.isInfinite(d)) return String.valueOf((long) d);
            return String.valueOf(d);
        }
        return String.valueOf(o);
    }

    public static double dbl(Object o) {
        String v = s(o);
        if (v.isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    public static long lng(Object o) {
        String v = s(o);
        if (v.isEmpty()) return Long.MIN_VALUE;
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            try {
                return (long) Double.parseDouble(v);
            } catch (NumberFormatException ex) {
                return Long.MIN_VALUE;
            }
        }
    }

    public static String pinHash(String pin) {
        return Crypto.md5Hex(pin);
    }
}
