package com.gmkim.sealionremote;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class TestCrypto {
    public static void main(String[] a) throws Exception {
        byte[] v = Files.readAllBytes(Paths.get("test/vectors.json"));
        @SuppressWarnings("unchecked")
        Map<String,Object> vec = (Map<String,Object>) Json.parse(new String(v, StandardCharsets.UTF_8));
        Bangcle.load(Files.newInputStream(Paths.get("assets/bangcle_tables.bin")));
        String pt = (String) vec.get("plaintext");
        String env = Bangcle.encodeEnvelope(pt);
        check("envelope", vec.get("envelope"), env);
        check("decode", pt, Bangcle.decodeEnvelope(env));
        check("md5", vec.get("md5"), Crypto.md5Hex("ABC"));
        check("pwdKey", vec.get("pwdKey"), Crypto.pwdLoginKey("password123"));
        Map<String,Object> fields = new LinkedHashMap<>();
        fields.put("b","2"); fields.put("a","1"); fields.put("countryCode","KR"); fields.put("language","ko");
        check("sha1mixed", vec.get("sha1mixed"), Crypto.sha1Mixed(Crypto.buildSignString(fields, "pwd123")));
        Map<String,Object> payload = new LinkedHashMap<>();
        payload.put("countryCode","KR"); payload.put("encryData","ABCD");
        payload.put("identifier","a@b.c"); payload.put("reqTimestamp","1700000000000");
        check("checkcode", vec.get("checkcode"), Crypto.computeCheckcode(payload));
        check("aes", vec.get("aes"), Crypto.aesEncryptHex("{\"x\":1}", Crypto.md5Hex("secret")));
        System.out.println("ALL OK");
    }
    static void check(String name, Object exp, Object got) {
        if (!String.valueOf(exp).equals(String.valueOf(got))) {
            System.out.println("FAIL " + name + "\n exp=" + exp + "\n got=" + got);
            System.exit(1);
        }
        System.out.println("ok " + name);
    }
}
