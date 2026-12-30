package com.gmkim.sealionremote;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.ParcelFileDescriptor;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Checks version.json on the GitHub repo and downloads a newer APK for installation. */
final class Updater {

    static final String REPO = "ggmo315-bit/Sealion7-Key";
    static final String BRANCH = "main";
    static final String VERSION_URL =
            "https://raw.githubusercontent.com/" + REPO + "/" + BRANCH + "/version.json";
    static final String VERSION_API_URL =
            "https://api.github.com/repos/" + REPO + "/contents/version.json?ref=" + BRANCH;
    static final String APK_URL_BASE =
            "https://raw.githubusercontent.com/" + REPO + "/" + BRANCH + "/";

    static class Info {
        int versionCode;
        String versionName;
        String apkUrl;
        String apkSha;
    }

    private Updater() {
    }

    static int currentVersionCode(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    static String currentVersionName(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    static Info fetchLatest() throws Exception {
        // GitHub API first (shorter CDN cache than raw.githubusercontent's 5 min),
        // then fall back to the raw URL.
        Exception last = null;
        try {
            return fetchLatestFrom(VERSION_API_URL + "&t=" + System.currentTimeMillis(), true);
        } catch (Exception e) {
            last = e;
        }
        try {
            return fetchLatestFrom(VERSION_URL + "?t=" + System.currentTimeMillis(), false);
        } catch (Exception e) {
            throw last != null ? last : e;
        }
    }

    private static Info fetchLatestFrom(String url, boolean api) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("User-Agent", "SealionRemote");
        conn.setRequestProperty("Accept", api ? "application/vnd.github.raw+json" : "application/json");
        conn.setRequestProperty("Cache-Control", "no-cache");
        int status = conn.getResponseCode();
        InputStream is = status >= 200 && status < 300 ? conn.getInputStream() : conn.getErrorStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if (is != null) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
        }
        conn.disconnect();
        if (status != 200) throw new Exception("버전 정보를 받지 못했어요 (HTTP " + status + ")");
        String text = new String(bos.toByteArray(), StandardCharsets.UTF_8).trim();
        Object parsed = Json.parse(text);
        if (!(parsed instanceof Map)) throw new Exception("버전 정보 형식이 올바르지 않아요");
        Map<?, ?> m = (Map<?, ?>) parsed;
        // If the API wrapped the file in a contents envelope, decode its base64 body.
        if (api && m.containsKey("content") && !m.containsKey("versionCode")) {
            String b64 = BydApi.s(m.get("content")).replace("\n", "").replace("\r", "").trim();
            byte[] raw = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            Object inner = Json.parse(new String(raw, StandardCharsets.UTF_8));
            if (!(inner instanceof Map)) throw new Exception("버전 정보 형식이 올바르지 않아요");
            m = (Map<?, ?>) inner;
        }
        Info info = new Info();
        info.versionCode = (int) BydApi.lng(m.get("versionCode"));
        if (info.versionCode == Long.MIN_VALUE) info.versionCode = (int) BydApi.lng(m.get("version_code"));
        info.versionName = BydApi.s(m.get("versionName"));
        if (info.versionName.isEmpty()) info.versionName = BydApi.s(m.get("version_name"));
        String apk = BydApi.s(m.get("apk"));
        if (apk.isEmpty()) apk = "Sealion7-Key.apk";
        if (apk.startsWith("http://") || apk.startsWith("https://")) info.apkUrl = apk;
        else info.apkUrl = APK_URL_BASE + apk;
        info.apkSha = BydApi.s(m.get("apkSha"));
        if (info.versionCode <= 0) throw new Exception("버전 정보에 versionCode가 없어요");
        return info;
    }

    static boolean canInstall(Context c) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                return c.getPackageManager().canRequestPackageInstalls();
            } catch (Exception e) {
                return false;
            }
        }
        return true;
    }

    static void openInstallPermissionSettings(Context c) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + c.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    static File apkFile(Context c) {
        return new File(c.getCacheDir(), "update.apk");
    }

    /** Download the APK into the cache directory. Returns the file; reports percent through listener. */
    static File download(Context c, Info info, ProgressListener listener) throws Exception {
        Exception last = null;
        // 1) Immutable blob SHA: no raw.githubusercontent CDN cache, so a fresh release is really fresh.
        if (info.apkSha != null && !info.apkSha.isEmpty()) {
            try {
                return downloadFromBlob(c, info, listener);
            } catch (Exception e) {
                last = e;
            }
        }
        // 2) Raw URL directly, cache-busted, a couple of attempts.
        String base = info.apkUrl;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return downloadFromUrl(c, info, base + (base.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis(), listener);
            } catch (Exception e) {
                last = e;
            }
        }
        // 3) github.com/raw alias, which follows a different cache path.
        String name = "Sealion7-Key.apk";
        int slash = base.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < base.length()) {
            name = base.substring(slash + 1);
            int q = name.indexOf('?');
            if (q >= 0) name = name.substring(0, q);
        }
        try {
            return downloadFromUrl(c, info,
                    "https://github.com/" + REPO + "/raw/" + BRANCH + "/" + name + "?t=" + System.currentTimeMillis(),
                    listener);
        } catch (Exception e) {
            last = e;
        }
        throw last != null ? last : new Exception("업데이트 파일을 받지 못했어요");
    }

    private static void validateApk(Context c, File f, Info info) throws Exception {
        if (f.length() < 100000) throw new Exception("받은 파일이 APK가 아닌 것 같아요");
        PackageInfo pi;
        try {
            pi = c.getPackageManager().getPackageArchiveInfo(f.getAbsolutePath(), 0);
        } catch (Exception e) {
            pi = null;
        }
        if (pi == null || pi.packageName == null || !c.getPackageName().equals(pi.packageName)) {
            throw new Exception("받은 파일이 이 앱의 설치 파일이 아니에요");
        }
        if (info.versionCode > 0 && pi.versionCode < info.versionCode) {
            throw new Exception("예전 버전 파일이 아직 남아 있어요. 잠시 후 다시 시도해 주세요");
        }
    }

    private static File downloadFromBlob(Context c, Info info, ProgressListener listener) throws Exception {
        String url = "https://api.github.com/repos/" + REPO + "/git/blobs/" + info.apkSha;
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent", "SealionRemote");
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        int status = conn.getResponseCode();
        if (status != 200) {
            conn.disconnect();
            throw new Exception("APK 정보를 받지 못했어요 (HTTP " + status + ")");
        }
        if (listener != null) listener.onProgress(5);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (InputStream is = conn.getInputStream()) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
        }
        conn.disconnect();
        Object parsed = Json.parse(new String(bos.toByteArray(), StandardCharsets.UTF_8));
        if (!(parsed instanceof Map)) throw new Exception("APK 정보 형식이 올바르지 않아요");
        String b64 = BydApi.s(((Map<?, ?>) parsed).get("content")).replace("\n", "").replace("\r", "");
        byte[] apk = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
        if (listener != null) listener.onProgress(70);
        File out = apkFile(c);
        File tmp = new File(c.getCacheDir(), "update.apk.part");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(apk);
        }
        validateApk(c, tmp, info);
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) {
            tmp.delete();
            throw new Exception("다운로드한 파일을 저장하지 못했어요");
        }
        if (listener != null) listener.onProgress(100);
        return out;
    }

    private static File downloadFromUrl(Context c, Info info, String dl, ProgressListener listener) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(dl).openConnection();
        conn.setConnectTimeout(20000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", "SealionRemote");
        conn.setRequestProperty("Cache-Control", "no-cache");
        int status = conn.getResponseCode();
        if (status != 200) {
            conn.disconnect();
            throw new Exception("APK를 받지 못했어요 (HTTP " + status + ")");
        }
        long total = conn.getContentLengthLong();
        File out = apkFile(c);
        File tmp = new File(c.getCacheDir(), "update.apk.part");
        try (InputStream is = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            long done = 0;
            int n;
            int lastPct = -1;
            while ((n = is.read(buf)) > 0) {
                fos.write(buf, 0, n);
                done += n;
                if (total > 0 && listener != null) {
                    int pct = (int) (done * 100 / total);
                    if (pct != lastPct) {
                        lastPct = pct;
                        listener.onProgress(pct);
                    }
                }
            }
        }
        conn.disconnect();
        try {
            validateApk(c, tmp, info);
        } catch (Exception e) {
            tmp.delete();
            throw e;
        }
        if (out.exists()) out.delete();
        if (!tmp.renameTo(out)) {
            tmp.delete();
            throw new Exception("다운로드한 파일을 저장하지 못했어요");
        }
        return out;
    }

    interface ProgressListener {
        void onProgress(int percent);
    }

    static Intent installIntent(Context c) {
        Uri uri = Uri.parse("content://" + c.getPackageName() + ".apkprovider/update.apk");
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.setClipData(ClipData.newRawUri("apk", uri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }
}
