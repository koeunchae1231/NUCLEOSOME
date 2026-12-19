package com.nucleosome.local;

import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Crypto {
    private static final SecureRandom RANDOM = new SecureRandom();
    static byte[] random(int n) {
        byte[] b = new byte[n];
        RANDOM.nextBytes(b);
        return b;
    }
    static String token() { return HexFormat.of().formatHex(random(32)); }
    static byte[] sha(byte[] value) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(value);
    }
    static String mac(byte[] key, String value) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(value.getBytes(UTF_8)));
    }
    static void require(boolean ok) {
        if (!ok) throw new SecurityException("DENIED");
    }
    static byte[] seal(byte[] key, String aad, byte[] plain) throws Exception {
        byte[] iv = random(12);
        byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, key, iv, aad).doFinal(plain);
        return ByteBuffer.allocate(12 + encrypted.length).put(iv).put(encrypted).array();
    }
    static byte[] open(byte[] key, String aad, byte[] box) throws Exception {
        require(box.length >= 28);
        return cipher(Cipher.DECRYPT_MODE, key, Arrays.copyOf(box,12), aad)
            .doFinal(box,12,box.length-12);
    }
    private static Cipher cipher(int mode, byte[] key, byte[] iv, String aad) throws Exception {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key,"AES"), new GCMParameterSpec(128,iv));
        c.updateAAD(aad.getBytes(UTF_8));
        return c;
    }
}
