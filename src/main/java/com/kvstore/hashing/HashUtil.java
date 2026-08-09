package com.kvstore.hashing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * MD5-based hashing helper. MD5 is used purely as a fast, well-distributed
 * 128-bit hash for ring placement -- no cryptographic property is relied on.
 */
public final class HashUtil {

    private HashUtil() {}

    /**
     * Hashes the given input and folds the first 8 bytes of the MD5 digest
     * into an unsigned 64-bit ring position (returned as a Java long, treated
     * as unsigned by callers that only ever compare/sort them).
     */
    public static long hash(String input) {
        byte[] digest = md5(input);
        long value = 0L;
        for (int i = 0; i < 8; i++) {
            value = (value << 8) | (digest[i] & 0xFFL);
        }
        return value;
    }

    private static byte[] md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            return md.digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            // MD5 is guaranteed present on every standard JVM.
            throw new IllegalStateException("MD5 algorithm not available", e);
        }
    }
}
