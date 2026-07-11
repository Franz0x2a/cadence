package com.cadence.api.security;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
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
    private final KeyDeriver keyDeriver;

    public PasswordService() {
        this(PasswordService::deriveWithJce);
    }

    PasswordService(KeyDeriver keyDeriver) {
        this.keyDeriver = Objects.requireNonNull(keyDeriver, "keyDeriver");
    }

    public String hash(String password) {
        Objects.requireNonNull(password, "password");
        char[] passwordBuffer = password.toCharArray();
        byte[] salt = new byte[SALT_LENGTH_BYTES];
        byte[] key = null;
        secureRandom.nextBytes(salt);

        try {
            key = keyDeriver.derive(passwordBuffer, salt);
            return SCHEME + "$" + ITERATIONS + "$"
                    + Base64.getEncoder().encodeToString(salt) + "$"
                    + Base64.getEncoder().encodeToString(key);
        } catch (GeneralSecurityException error) {
            throw cryptoFailure(error);
        } finally {
            Arrays.fill(passwordBuffer, '\0');
            Arrays.fill(salt, (byte) 0);
            clear(key);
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

        char[] passwordBuffer = null;
        byte[] salt = null;
        byte[] expected = null;
        byte[] actual = null;
        try {
            salt = decodeCanonicalBase64(parts[2]);
            expected = decodeCanonicalBase64(parts[3]);
            if (salt.length != SALT_LENGTH_BYTES || expected.length != KEY_LENGTH_BYTES) {
                return false;
            }

            passwordBuffer = password.toCharArray();
            actual = keyDeriver.derive(passwordBuffer, salt);
            return MessageDigest.isEqual(actual, expected);
        } catch (IllegalArgumentException error) {
            return false;
        } catch (GeneralSecurityException error) {
            throw cryptoFailure(error);
        } finally {
            if (passwordBuffer != null) {
                Arrays.fill(passwordBuffer, '\0');
            }
            clear(salt);
            clear(expected);
            clear(actual);
        }
    }

    private static byte[] deriveWithJce(char[] password, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec specification = new PBEKeySpec(
                password,
                salt,
                ITERATIONS,
                KEY_LENGTH_BYTES * Byte.SIZE);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(specification).getEncoded();
        } finally {
            specification.clearPassword();
        }
    }

    private static IllegalStateException cryptoFailure(GeneralSecurityException error) {
        return new IllegalStateException(ALGORITHM + " operation failed", error);
    }

    private static void clear(byte[] value) {
        if (value != null) {
            Arrays.fill(value, (byte) 0);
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

    @FunctionalInterface
    interface KeyDeriver {
        byte[] derive(char[] password, byte[] salt) throws GeneralSecurityException;
    }
}
