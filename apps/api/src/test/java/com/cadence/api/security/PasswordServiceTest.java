package com.cadence.api.security;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class PasswordServiceTest {

    private static final String PASSWORD = "correct horse battery staple";
    private static final String SALT_BASE64 = "AAECAwQFBgcICQoLDA0ODw==";
    private static final String KEY_BASE64 = "GEZcreCWwYW19gdliR/KP3RHfiP9m2/Ij694MakXU6w=";
    private static final String TYPESCRIPT_VECTOR =
            "pbkdf2$210000$" + SALT_BASE64 + "$" + KEY_BASE64;
    // Generated with Node.js crypto.pbkdf2Sync using the same fixed salt.
    private static final String NODE_UNICODE_VECTOR =
            "pbkdf2$210000$" + SALT_BASE64 + "$bwAQn7cSJwQgplQWfKVsf5+YZkkp/onTNoKkg22vP8I=";

    private final PasswordService service = new PasswordService();

    @Test
    void verifiesKnownTypeScriptPbkdf2Vector() {
        assertAll(
                () -> assertTrue(service.verify(PASSWORD, TYPESCRIPT_VECTOR)),
                () -> assertFalse(service.verify("wrong password", TYPESCRIPT_VECTOR)));
    }

    @Test
    void verifiesNodeUnicodePbkdf2Vector() {
        assertTrue(service.verify("\u5bc6\u7801\ud83d\udd10", NODE_UNICODE_VECTOR));
    }

    @Test
    void surfacesCryptoProviderFailures() {
        GeneralSecurityException providerFailure = new GeneralSecurityException("provider unavailable");
        PasswordService failingService = new PasswordService((password, salt) -> {
            throw providerFailure;
        });

        IllegalStateException thrown = assertThrows(
                IllegalStateException.class,
                () -> failingService.verify(PASSWORD, TYPESCRIPT_VECTOR));

        assertSame(providerFailure, thrown.getCause());
    }

    @Test
    void rejectsMalformedBase64BeforeUsingCryptoProvider() {
        PasswordService failingService = new PasswordService((password, salt) -> {
            throw new GeneralSecurityException("provider unavailable");
        });

        assertFalse(failingService.verify(
                PASSWORD,
                "pbkdf2$210000$!!!!!!!!!!!!!!!!!!!!!!!!$" + KEY_BASE64));
    }

    @Test
    void rejectsMalformedHashesWithoutThrowing() {
        List<String> malformed = List.of(
                "pbkdf2$210000$" + SALT_BASE64,
                TYPESCRIPT_VECTOR + "$extra",
                "scrypt$210000$" + SALT_BASE64 + "$" + KEY_BASE64,
                "PBKDF2$210000$" + SALT_BASE64 + "$" + KEY_BASE64,
                "pbkdf2$210001$" + SALT_BASE64 + "$" + KEY_BASE64,
                "pbkdf2$0210000$" + SALT_BASE64 + "$" + KEY_BASE64,
                "pbkdf2$210000$!!!!!!!!!!!!!!!!!!!!!!!!$" + KEY_BASE64,
                "pbkdf2$210000$" + SALT_BASE64 + "$!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!!",
                "pbkdf2$210000$AAECAwQFBgcICQoLDA0ODw$" + KEY_BASE64,
                "pbkdf2$210000$" + SALT_BASE64 + "$GEZcreCWwYW19gdliR/KP3RHfiP9m2/Ij694MakXU6w",
                "pbkdf2$210000$" + base64Bytes(15) + "$" + KEY_BASE64,
                "pbkdf2$210000$" + SALT_BASE64 + "$" + base64Bytes(31));
        List<Executable> assertions = new ArrayList<>();

        for (String encoded : malformed) {
            assertions.add(() -> assertFalse(service.verify(PASSWORD, encoded), encoded));
        }
        assertions.add(() -> assertFalse(service.verify(PASSWORD, null)));
        assertions.add(() -> assertFalse(service.verify(null, TYPESCRIPT_VECTOR)));

        assertAll(assertions);
    }

    @Test
    void createsHashesWithCompatibleStructure() {
        String encoded = service.hash(PASSWORD);
        String[] parts = encoded.split("\\$", -1);

        assertEquals(4, parts.length);
        assertAll(
                () -> assertEquals("pbkdf2", parts[0]),
                () -> assertEquals("210000", parts[1]),
                () -> assertEquals(16, decodeCanonicalBase64(parts[2]).length),
                () -> assertEquals(32, decodeCanonicalBase64(parts[3]).length));
    }

    @Test
    void createsHashesWithRandomSalts() {
        String firstSalt = service.hash(PASSWORD).split("\\$", -1)[2];
        String secondSalt = service.hash(PASSWORD).split("\\$", -1)[2];

        assertNotEquals(firstSalt, secondSalt);
    }

    private static byte[] decodeCanonicalBase64(String value) {
        assertEquals(0, value.length() % 4);
        byte[] decoded = assertDoesNotThrow(() -> Base64.getDecoder().decode(value));
        assertEquals(value, Base64.getEncoder().encodeToString(decoded));
        return decoded;
    }

    private static String base64Bytes(int length) {
        return Base64.getEncoder().encodeToString(new byte[length]);
    }
}
