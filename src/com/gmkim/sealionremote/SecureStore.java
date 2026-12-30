package com.gmkim.sealionremote;

import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** AES-GCM encryption of saved secrets with a key held in Android Keystore. */
final class SecureStore {
    private static final String ALIAS = "sealionremote_secret_v1";
    private static final String TRANSFORM = "AES/GCM/NoPadding";
    private static final String PREFIX = "enc1:";
    private static final String FALLBACK_PREFIX = "b64:";

    private SecureStore() {
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias(ALIAS)) {
            try {
                generateKey(256);
            } catch (Exception e) {
                // Some devices/older Keystore builds fail with 256-bit keys.
                generateKey(128);
            }
        }
        return (SecretKey) ks.getKey(ALIAS, null);
    }

    private static void generateKey(int bits) throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(bits)
                .build());
        kg.generateKey();
    }

    static String encrypt(Context c, String plain) {
        if (plain == null || plain.isEmpty()) return "";
        try {
            Cipher ci = Cipher.getInstance(TRANSFORM);
            ci.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = ci.getIV();
            byte[] ct = ci.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[1 + iv.length + ct.length];
            out[0] = (byte) iv.length;
            System.arraycopy(iv, 0, out, 1, iv.length);
            System.arraycopy(ct, 0, out, 1 + iv.length, ct.length);
            return PREFIX + Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Exception e) {
            // Keystore failure must not lose the saved login: keep it app-private.
            try {
                return FALLBACK_PREFIX + Base64.encodeToString(
                        plain.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    static String decrypt(Context c, String stored) {
        if (stored == null || stored.isEmpty()) return "";
        if (stored.startsWith(FALLBACK_PREFIX)) {
            try {
                return new String(Base64.decode(stored.substring(FALLBACK_PREFIX.length()), Base64.NO_WRAP),
                        StandardCharsets.UTF_8);
            } catch (Exception e) {
                return "";
            }
        }
        if (!stored.startsWith(PREFIX)) return stored;
        try {
            byte[] all = Base64.decode(stored.substring(PREFIX.length()), Base64.NO_WRAP);
            int ivLen = all[0] & 0xFF;
            byte[] iv = new byte[ivLen];
            byte[] ct = new byte[all.length - 1 - ivLen];
            System.arraycopy(all, 1, iv, 0, ivLen);
            System.arraycopy(all, 1 + ivLen, ct, 0, ct.length);
            Cipher ci = Cipher.getInstance(TRANSFORM);
            ci.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, iv));
            return new String(ci.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }
}
