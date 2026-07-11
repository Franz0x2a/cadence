package com.cadence.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cadence.api.db.Database;
import com.cadence.api.db.TestDatabaseCleaner;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
class AuthServiceTest {

    @Inject
    Database database;

    @Inject
    UserRepository users;

    @Inject
    PasswordService passwords;

    @Inject
    AuthService auth;

    @Inject
    SessionService sessions;

    @BeforeEach
    void setUp() throws Exception {
        TestDatabaseCleaner.clean(database);
        users.insert(new UserRecord(
                "usr_admin",
                "admin@example.com",
                passwords.hash("correct-password"),
                "Administrator",
                "admin",
                "2026-06-23T12:00:00.000Z",
                "2026-06-23T12:00:00.000Z"));
    }

    @AfterEach
    void tearDown() throws Exception {
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void normalizesEmailAndReturnsOnlyTheSafeUserDto() {
        LoginResult result = auth.login("  ADMIN@Example.COM  ", "correct-password").orElseThrow();

        assertEquals("usr_admin", result.user().id());
        assertEquals("admin@example.com", result.user().email());
        assertEquals("Administrator", result.user().displayName());
        assertEquals("admin", result.user().role());
        assertTrue(result.session().token().matches("[0-9a-f-]{36}"));
        assertFalse(result.user().toString().contains("correct-password"));
        assertFalse(result.user().toString().contains("pbkdf2$"));
    }

    @Test
    void rejectsMissingUsersAndWrongPasswords() {
        assertTrue(auth.login("missing@example.com", "correct-password").isEmpty());
        assertTrue(auth.login("admin@example.com", "wrong-password").isEmpty());
    }

    @Test
    void verifiesAValidDummyHashForUnknownEmails() {
        RecordingPasswordService recordingPasswords = new RecordingPasswordService();
        AuthService service = new AuthService(users, recordingPasswords, sessions);

        assertTrue(service.login("missing@example.com", "password-guess").isEmpty());

        assertEquals(1, recordingPasswords.verifyCalls);
        assertEquals("password-guess", recordingPasswords.password);
        AtomicBoolean derived = new AtomicBoolean();
        PasswordService formatVerifier = new PasswordService((password, salt) -> {
            derived.set(true);
            return new byte[32];
        });
        assertTrue(formatVerifier.verify("password-guess", recordingPasswords.encoded));
        assertTrue(derived.get());
    }

    @Test
    void readsSafeUsersById() {
        AuthUserDto user = auth.getUser("usr_admin").orElseThrow();

        assertEquals("admin@example.com", user.email());
        assertTrue(auth.getUser("usr_missing").isEmpty());
    }

    @Test
    void redactsPasswordHashesFromUserRecordStrings() {
        UserRecord user = new UserRecord(
                "usr_1",
                "admin@example.com",
                "pbkdf2$210000$salt$key",
                "Administrator",
                "admin",
                "2026-06-23T12:00:00.000Z",
                "2026-06-23T12:00:00.000Z");

        assertFalse(user.toString().contains(user.passwordHash()));
    }

    private static final class RecordingPasswordService extends PasswordService {

        private int verifyCalls;
        private String password;
        private String encoded;

        @Override
        public boolean verify(String password, String encoded) {
            verifyCalls++;
            this.password = password;
            this.encoded = encoded;
            return false;
        }
    }
}
