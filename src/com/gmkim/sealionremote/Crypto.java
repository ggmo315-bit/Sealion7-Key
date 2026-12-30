package com.gmkim.sealionremote;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Hash, signing and AES helpers ported from pyBYD. */
public final class Crypto {

    private Crypto() {}

    public static String md5Hex(String value) {
        return hex(md5(value.getBytes(StandardCharsets.UTF_8))).toUpperCase();
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static byte[] md5(byte[] data) {
        try {
            return MessageDigest.getInstance("MD5").digest(data);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** Login AES key: MD5(MD5(password)). */
    public static String pwdLoginKey(String password) {
        return md5Hex(md5Hex(password));
    }

    /** SHA1, alternated-case hex, even-index zeros removed. */
    public static String sha1Mixed(String value) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-1").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        StringBuilder mixed = new StringBuilder();
        for (int i = 0; i < digest.length; i++) {
            String h = String.format("%02x", digest[i]);
            if (i % 2 == 0) h = h.toUpperCase();
            mixed.append(h);
        }
        StringBuilder out = new StringBuilder();
        for (int j = 0; j < mixed.length(); j++) {
            char ch = mixed.charAt(j);
            if (ch == '0' && j % 2 == 0) continue;
            out.append(ch);
        }
        return out.toString();
    }

    /** checkcode: MD5 of compact JSON with chunk reordering (lowercase hex). */
    public static String computeCheckcode(Map<String, Object> payload) {
        String compact = Json.encode(payload);
        String md5 = hex(md5(compact.getBytes(StandardCharsets.UTF_8)));
        return md5.substring(24, 32) + md5.substring(8, 16)
                + md5.substring(16, 24) + md5.substring(0, 8);
    }

    /** Build sign string: sorted keys as k=v joined by '&', then &password=... */
    public static String buildSignString(Map<String, Object> fields, String password) {
        List<String> keys = new ArrayList<>(fields.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            Object v = fields.get(k);
            sb.append(k).append('=').append(v == null ? "null" : String.valueOf(v)).append('&');
        }
        sb.append("password=").append(password);
        return sb.toString();
    }

    private static byte[] parseHexKey(String hexKey) {
        String t = hexKey.trim();
        if (t.startsWith("0x") || t.startsWith("0X")) t = t.substring(2);
        byte[] out = new byte[t.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(t.substring(i * 2, i * 2 + 2), 16);
        return out;
    }

    /** AES-128-CBC encrypt with zero IV, PKCS7 pad, uppercase hex output. */
    public static String aesEncryptHex(String plaintext, String keyHex) {
        try {
            byte[] key = parseHexKey(keyHex);
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
            return hex(c.doFinal(plaintext.getBytes(StandardCharsets.UTF_8))).toUpperCase();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static String aesDecryptUtf8(String cipherHex, String keyHex) {
        try {
            byte[] key = parseHexKey(keyHex);
            byte[] ct = parseHexKey(cipherHex);
            Cipher c = Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(new byte[16]));
            return new String(c.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** Random uppercase hex string of nBytes bytes. */
    public static String randomHex(int nBytes) {
        java.security.SecureRandom r = new java.security.SecureRandom();
        byte[] b = new byte[nBytes];
        r.nextBytes(b);
        return hex(b).toUpperCase();
    }
}
