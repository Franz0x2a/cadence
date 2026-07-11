package com.cadence.api.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class PasswordService {

    private static final String SCHEME = "pbkdf2";
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int ITERATIONS = 210_000;
    private static final int SALT_LENGTH_BYTES = 16;
    private static final int KEY_LENGTH_BYTES = 32;

    private final SecureRandom secureRandom = new SecureRandom();

    public String hash(String password) {
        Objects.requireNonNull(password, "password");
        byte[] salt = new byte[SALT_LENGTH_BYTES];
        secureRandom.nextBytes(salt);

        try {
            byte[] key = derive(password, salt);
            return SCHEME + "$" + ITERATIONS + "$"
                    + Base64.getEncoder().encodeToString(salt) + "$"
                    + Base64.getEncoder().encodeToString(key);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException(ALGORITHM + " is unavailable", error);
        }
    }

    public boolean verify(String password, String encoded) {
        if (password == null || encoded == null) {
            return false;
        }

        String[] parts = encoded.split("\\$", -1);
        if (parts.length != 4
                || !SCHEME.equals(parts[0])
                || !Integer.toString(ITERATIONS).equals(parts[1])) {
            return false;
        }

        try {
            byte[] salt = decodeCanonicalBase64(parts[2]);
            byte[] expected = decodeCanonicalBase64(parts[3]);
            if (salt.length != SALT_LENGTH_BYTES || expected.length != KEY_LENGTH_BYTES) {
                return false;
            }

            byte[] actual = derive(password, salt);
            return MessageDigest.isEqual(actual, expected);
        } catch (GeneralSecurityException | IllegalArgumentException error) {
            return false;
        }
    }

    private static byte[] derive(String password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec specification = new PBEKeySpec(
                password.toCharArray(),
                salt,
                ITERATIONS,
                KEY_LENGTH_BYTES * Byte.SIZE);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(specification).getEncoded();
        } finally {
            specification.clearPassword();
        }
    }

    private static byte[] decodeCanonicalBase64(String value) {
        if (value.isEmpty() || value.length() % 4 != 0) {
            throw new IllegalArgumentException("Invalid Base64 length");
        }

        byte[] decoded = Base64.getDecoder().decode(value);
        if (!Base64.getEncoder().encodeToString(decoded).equals(value)) {
            throw new IllegalArgumentException("Non-canonical Base64 value");
        }
        return decoded;
    }
}
