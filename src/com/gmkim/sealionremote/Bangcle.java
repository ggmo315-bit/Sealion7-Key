package com.gmkim.sealionremote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Bangcle white-box AES envelope codec, ported from pyBYD
 * (src/pybyd/_crypto/_bangcle_block.py + bangcle.py).
 *
 * Table file format (bangcle_tables.bin):
 *   magic "BGTB", uint16 LE version=1, uint16 LE count=8,
 *   8 index entries (offset uint32 LE, length uint32 LE),
 *   then concatenated tables in order:
 *   inv_round, inv_xor, inv_first, round, xor, final, perm_decrypt, perm_encrypt
 */
public final class Bangcle {

    private static final int[] SPEC_LEN = {
        0x28000, 0x3C000, 0x1000, 0x28000, 0x3C000, 0x1000, 8, 8
    };

    private static byte[] invRound, invXor, invFirst, roundTbl, xorTbl, finalTbl, permDecrypt, permEncrypt;
    private static boolean loaded = false;

    private Bangcle() {}

    public static synchronized void load(InputStream in) throws IOException {
        if (loaded) return;
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        load(bos.toByteArray());
    }

    public static synchronized void load(byte[] data) {
        if (loaded) return;
        if (data.length < 72) throw new IllegalArgumentException("table file too short");
        if (!(data[0] == 'B' && data[1] == 'G' && data[2] == 'T' && data[3] == 'B'))
            throw new IllegalArgumentException("bad magic");
        int version = (data[4] & 0xFF) | ((data[5] & 0xFF) << 8);
        if (version != 1) throw new IllegalArgumentException("bad version " + version);
        int count = (data[6] & 0xFF) | ((data[7] & 0xFF) << 8);
        if (count != 8) throw new IllegalArgumentException("bad table count " + count);

        byte[][] t = new byte[8][];
        for (int i = 0; i < 8; i++) {
            int idx = 8 + i * 8;
            int off = intLE(data, idx);
            int len = intLE(data, idx + 4);
            if (len != SPEC_LEN[i]) throw new IllegalArgumentException("table " + i + " bad length " + len);
            byte[] arr = new byte[len];
            System.arraycopy(data, off, arr, 0, len);
            t[i] = arr;
        }
        invRound = t[0]; invXor = t[1]; invFirst = t[2];
        roundTbl = t[3]; xorTbl = t[4]; finalTbl = t[5];
        permDecrypt = t[6]; permEncrypt = t[7];
        loaded = true;
    }

    private static int intLE(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
             | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static int u32LE(byte[] b, int off) {
        // tables hold 32-bit values; all uses mask the relevant nibbles only.
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
             | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static void writeU32LE(byte[] b, int off, int v) {
        b[off] = (byte) v; b[off + 1] = (byte) (v >>> 8);
        b[off + 2] = (byte) (v >>> 16); b[off + 3] = (byte) (v >>> 24);
    }

    private static void prepareMatrix(byte[] input, byte[] out) {
        for (int col = 0; col < 4; col++)
            for (int row = 0; row < 4; row++)
                out[col * 8 + row] = input[col + row * 4];
    }

    private static byte[] encryptBlock(byte[] block, int roundEnd) {
        byte[] state = new byte[32];
        byte[] temp64 = new byte[64];
        byte[] output = new byte[16];
        prepareMatrix(block, state);
        int param3 = roundEnd;
        int rounds = Math.min(9, Math.max(0, param3));

        for (int rnd = 0; rnd < rounds; rnd++) {
            int l_var21 = rnd * 4;
            int perm_ptr = 0;
            for (int i = 0; i < 4; i++) {
                int b_var4 = permEncrypt[perm_ptr] & 0xFF;
                int l_var16 = i * 8;
                int base = i * 16;
                for (int j = 0; j < 4; j++) {
                    int u_var8 = (b_var4 + j) & 3;
                    int byte_val = state[l_var16 + u_var8] & 0xFF;
                    int idx = byte_val + (i + (l_var21 + u_var8) * 4) * 256;
                    int value = u32LE(roundTbl, idx * 4);
                    writeU32LE(temp64, base + j * 4, value);
                }
                perm_ptr += 2;
            }
            int i_var16 = 1;
            for (int l_var22 = 0; l_var22 < 4; l_var22++) {
                int pb = l_var22;
                for (int l_var10 = 0; l_var10 < 4; l_var10++) {
                    int local10 = temp64[pb] & 0xFF;
                    int u_var7 = local10 & 0xF;
                    int u_var26 = local10 & 0xF0;
                    int local_f0 = temp64[pb + 0x10] & 0xFF;
                    int local_f1 = temp64[pb + 0x20] & 0xFF;
                    int local_f2 = temp64[pb + 0x30] & 0xFF;
                    int l_var2 = l_var10 * 0x18 + rnd * 0x60;
                    int i_var25 = i_var16;
                    for (int l_var17 = 0; l_var17 < 3; l_var17++) {
                        int inner = (l_var17 == 0) ? local_f0 : (l_var17 == 1 ? local_f1 : local_f2);
                        int u_var1 = (inner << 4) & 0xFF;
                        int u_var27 = u_var7 | u_var1;
                        u_var26 = ((u_var26 >> 4) | ((inner >> 4) << 4)) & 0xFF;
                        int idx1 = (l_var2 + (i_var25 - 1)) * 0x100 + u_var27;
                        u_var7 = xorTbl[idx1] & 0xF;
                        int idx2 = (l_var2 + i_var25) * 0x100 + u_var26;
                        int b_var4_new = xorTbl[idx2] & 0xFF;
                        u_var26 = (b_var4_new & 0xF) << 4;
                        i_var25 += 2;
                    }
                    state[l_var10 + l_var22 * 8] = (byte) ((u_var26 | u_var7) & 0xFF);
                    pb += 4;
                }
                i_var16 += 6;
            }
        }

        if (param3 == 10) {
            byte[] tmp32 = new byte[32];
            System.arraycopy(state, 0, tmp32, 0, 32);
            int u_var13 = 3, u_var9 = 2, u_var11 = 1, u_var8e = 0;
            for (int row = 0; row < 4; row++) {
                int row0 = (u_var8e + row) & 3;
                state[row] = finalTbl[(tmp32[row0] & 0xFF) + row0 * 0x400];

                int row1 = (u_var11 + row) & 3;
                state[8 + row] = finalTbl[(tmp32[8 + row1] & 0xFF) + row1 * 0x400 + 0x100];

                int row2 = (u_var9 + row) & 3;
                state[0x10 + row] = finalTbl[(tmp32[0x10 + row2] & 0xFF) + row2 * 0x400 + 0x200];

                int row3 = (u_var13 + row) & 3;
                state[0x18 + row] = finalTbl[(tmp32[0x18 + row3] & 0xFF) + row3 * 0x400 + 0x300];
            }
        }

        for (int col = 0; col < 4; col++)
            for (int row = 0; row < 4; row++)
                output[col + row * 4] = state[col * 8 + row];
        return output;
    }

    private static byte[] decryptBlock(byte[] block, int roundStart) {
        byte[] state = new byte[32];
        byte[] temp64 = new byte[64];
        byte[] output = new byte[16];
        prepareMatrix(block, state);
        int param3 = roundStart;

        for (int rnd = 9; rnd > Math.max(0, param3 - 1); rnd--) {
            int l_var21 = rnd * 4;
            int perm_ptr = 0;
            for (int i = 0; i < 4; i++) {
                int b_var3 = permDecrypt[perm_ptr] & 0xFF;
                int l_var16 = i * 8;
                int base = i * 16;
                for (int j = 0; j < 4; j++) {
                    int u_var7 = (b_var3 + j) & 3;
                    int byte_val = state[l_var16 + u_var7] & 0xFF;
                    int idx = byte_val + (i + (l_var21 + u_var7) * 4) * 256;
                    int value = u32LE(invRound, idx * 4);
                    writeU32LE(temp64, base + j * 4, value);
                }
                perm_ptr += 2;
            }
            int i_var15 = 1;
            for (int l_var21x = 0; l_var21x < 4; l_var21x++) {
                int pb = l_var21x;
                for (int l_var9x = 0; l_var9x < 4; l_var9x++) {
                    int local10 = temp64[pb] & 0xFF;
                    int u_var6 = local10 & 0xF;
                    int u_var26 = local10 & 0xF0;
                    int local_f0 = temp64[pb + 0x10] & 0xFF;
                    int local_f1 = temp64[pb + 0x20] & 0xFF;
                    int local_f2 = temp64[pb + 0x30] & 0xFF;
                    int l_var2 = l_var9x * 0x18 + rnd * 0x60;
                    int i_var25 = i_var15;
                    for (int l_var16 = 0; l_var16 < 3; l_var16++) {
                        int inner = (l_var16 == 0) ? local_f0 : (l_var16 == 1 ? local_f1 : local_f2);
                        int u_var1 = (inner << 4) & 0xFF;
                        int u_var27 = u_var6 | u_var1;
                        u_var26 = ((u_var26 >> 4) | ((inner >> 4) << 4)) & 0xFF;
                        int idx1 = (l_var2 + (i_var25 - 1)) * 0x100 + u_var27;
                        u_var6 = invXor[idx1] & 0xF;
                        int idx2 = (l_var2 + i_var25) * 0x100 + u_var26;
                        int b_var3_new = invXor[idx2] & 0xFF;
                        u_var26 = (b_var3_new & 0xF) << 4;
                        i_var25 += 2;
                    }
                    state[l_var9x + l_var21x * 8] = (byte) ((u_var26 | u_var6) & 0xFF);
                    pb += 4;
                }
                i_var15 += 6;
            }
        }

        if (param3 == 1) {
            byte[] tmp32 = new byte[32];
            System.arraycopy(state, 0, tmp32, 0, 32);
            int u_var8 = 1, u_var10 = 3, u_var12 = 2;
            for (int row = 0; row < 4; row++) {
                state[row] = invFirst[(tmp32[row] & 0xFF) + row * 0x400];

                int row1 = u_var10 & 3;
                state[8 + row] = invFirst[(tmp32[8 + row1] & 0xFF) + row1 * 0x400 + 0x100];

                int row2 = u_var12 & 3;
                state[0x10 + row] = invFirst[(tmp32[0x10 + row2] & 0xFF) + row2 * 0x400 + 0x200];

                int row3 = u_var8 & 3;
                state[0x18 + row] = invFirst[(tmp32[0x18 + row3] & 0xFF) + row3 * 0x400 + 0x300];

                u_var8 += 1;
                u_var10 += 1;
                u_var12 += 1;
            }
        }

        for (int col = 0; col < 4; col++)
            for (int row = 0; row < 4; row++)
                output[col + row * 4] = state[col * 8 + row];
        return output;
    }

    public static byte[] encryptCbc(byte[] data) {
        if (data.length % 16 != 0) throw new IllegalArgumentException("not multiple of 16");
        byte[] result = new byte[data.length];
        byte[] prev = new byte[16];
        for (int off = 0; off < data.length; off += 16) {
            byte[] block = new byte[16];
            for (int i = 0; i < 16; i++) block[i] = (byte) (data[off + i] ^ prev[i]);
            byte[] enc = encryptBlock(block, 10);
            System.arraycopy(enc, 0, result, off, 16);
            prev = enc;
        }
        return result;
    }

    public static byte[] decryptCbc(byte[] data) {
        if (data.length % 16 != 0) throw new IllegalArgumentException("not multiple of 16");
        byte[] result = new byte[data.length];
        byte[] prev = new byte[16];
        for (int off = 0; off < data.length; off += 16) {
            byte[] block = new byte[16];
            System.arraycopy(data, off, block, 0, 16);
            byte[] dec = decryptBlock(block, 1);
            for (int i = 0; i < 16; i++) result[off + i] = (byte) (dec[i] ^ prev[i]);
            prev = block;
        }
        return result;
    }

    private static byte[] addPkcs7(byte[] data) {
        int pad = 16 - (data.length % 16);
        byte[] out = new byte[data.length + pad];
        System.arraycopy(data, 0, out, 0, data.length);
        for (int i = data.length; i < out.length; i++) out[i] = (byte) pad;
        return out;
    }

    private static byte[] stripPkcs7(byte[] data) {
        if (data.length == 0) return data;
        int pad = data[data.length - 1] & 0xFF;
        if (pad < 1 || pad > 16 || pad > data.length) return data;
        byte[] out = new byte[data.length - pad];
        System.arraycopy(data, 0, out, 0, out.length);
        return out;
    }

    public static String encodeEnvelope(String plaintext) {
        byte[] padded = addPkcs7(plaintext.getBytes(StandardCharsets.UTF_8));
        byte[] ct = encryptCbc(padded);
        return "F" + Base64.getEncoder().encodeToString(ct);
    }

    public static String decodeEnvelope(String envelope) {
        String s = envelope.replace(" ", "").replace("\t", "")
                .replace("\n", "").replace("\r", "").trim();
        s = s.replace("-", "+").replace("_", "/");
        if (s.isEmpty()) throw new IllegalArgumentException("empty envelope");
        if (!s.startsWith("F")) throw new IllegalArgumentException("envelope must start with F");
        s = s.substring(1);
        int rem = s.length() % 4;
        if (rem != 0) {
            StringBuilder sb = new StringBuilder(s);
            for (int i = 0; i < 4 - rem; i++) sb.append('=');
            s = sb.toString();
        }
        byte[] ct = Base64.getDecoder().decode(s);
        byte[] pt = stripPkcs7(decryptCbc(ct));
        return new String(pt, StandardCharsets.UTF_8);
    }
}
