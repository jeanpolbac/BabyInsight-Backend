package com.example.babyinsightbackend.support;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Supplies a throwaway JWT signing key for tests.
 *
 * <p>The application refuses to start without JWT_SECRET, and it is decoded as base64,
 * so tests need 50 bytes of base64 key material. Generating it per run keeps real key
 * material out of the repository.
 */
public final class TestJwtSecret {

    private TestJwtSecret() {
    }

    public static String randomBase64Key() {
        byte[] material = new byte[50];
        new SecureRandom().nextBytes(material);
        return Base64.getEncoder().encodeToString(material);
    }
}
