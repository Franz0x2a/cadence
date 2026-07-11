package com.cadence.api.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cadence.api.common.IdGenerator;
import com.cadence.api.config.CadenceConfig;
import com.cadence.api.db.Database;
import com.cadence.api.db.TestDatabaseCleaner;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
class AdminBootstrapTest {

    private static final Instant NOW = Instant.parse("2026-07-12T01:02:03.456Z");
    private static final UUID USER_UUID = UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");

    @Inject
    Database database;

    @Inject
    UserRepository users;

    @Inject
    PasswordService passwords;

    @BeforeEach
    void cleanBefore() throws Exception {
        TestDatabaseCleaner.clean(database);
    }

    @AfterEach
    void cleanAfter() throws Exception {
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void createsTheFirstAdministratorFromNormalizedCredentials() {
        bootstrap(" Admin@Example.COM ", "correct horse battery staple", false).onStart(null);

        UserRecord admin = users.findByNormalizedEmail("admin@example.com").orElseThrow();
        assertEquals(1L, users.countUsers());
        assertEquals("usr_aaaaaaaabbbb4ccc8dddeeeeeeeeeeee", admin.id());
        assertEquals("admin@example.com", admin.email());
        assertEquals("Administrator", admin.displayName());
        assertEquals("admin", admin.role());
        assertEquals("2026-07-12T01:02:03.456Z", admin.createdAt());
        assertEquals(admin.createdAt(), admin.updatedAt());
        assertTrue(passwords.verify("correct horse battery staple", admin.passwordHash()));
    }

    @Test
    void leavesAnExistingAdministratorPasswordUnchangedWithoutExplicitReset() {
        UserRecord existing = insertUser("usr_admin", "admin@example.com", "old password", "Existing Admin", "admin");

        bootstrap("ADMIN@example.com", "new password", false).onStart(null);

        UserRecord unchanged = users.findById(existing.id()).orElseThrow();
        assertEquals(existing.passwordHash(), unchanged.passwordHash());
        assertEquals(existing.updatedAt(), unchanged.updatedAt());
        assertTrue(passwords.verify("old password", unchanged.passwordHash()));
        assertFalse(passwords.verify("new password", unchanged.passwordHash()));
    }

    @Test
    void resetsOnlyTheExistingAdministratorPasswordWhenExplicitlyEnabled() {
        UserRecord existing = insertUser("usr_admin", "admin@example.com", "old password", "Existing Admin", "owner");

        bootstrap(" admin@example.com ", "new password", true).onStart(null);

        UserRecord reset = users.findById(existing.id()).orElseThrow();
        assertEquals(1L, users.countUsers());
        assertEquals(existing.id(), reset.id());
        assertEquals(existing.displayName(), reset.displayName());
        assertEquals(existing.role(), reset.role());
        assertEquals(existing.createdAt(), reset.createdAt());
        assertEquals("2026-07-12T01:02:03.456Z", reset.updatedAt());
        assertNotEquals(existing.passwordHash(), reset.passwordHash());
        assertTrue(passwords.verify("new password", reset.passwordHash()));
        assertFalse(passwords.verify("old password", reset.passwordHash()));
    }

    @Test
    void missingCredentialsDoNotBreakStartupWhenAUserAlreadyExists() {
        UserRecord existing = insertUser("usr_existing", "existing@example.com", "existing password", "Existing", "admin");

        assertDoesNotThrow(() -> bootstrap(null, null, false).onStart(null));

        UserRecord unchanged = users.findById(existing.id()).orElseThrow();
        assertEquals(1L, users.countUsers());
        assertEquals(existing.passwordHash(), unchanged.passwordHash());
        assertEquals(existing.updatedAt(), unchanged.updatedAt());
    }

    @Test
    void missingOrUnusableCredentialsDoNotCreateAnAdministrator() throws Exception {
        assertDoesNotThrow(() -> bootstrap(null, null, false).onStart(null));
        assertDoesNotThrow(() -> bootstrap("not-an-email", "password", false).onStart(null));
        assertDoesNotThrow(() -> bootstrap("admin@example.com", "   ", false).onStart(null));

        assertEquals(0L, users.countUsers());
    }

    @Test
    void doesNotCreateASecondAdministratorWhenOtherUsersAlreadyExist() {
        insertUser("usr_existing", "existing@example.com", "existing password", "Existing", "admin");

        bootstrap("admin@example.com", "new password", true).onStart(null);

        assertEquals(1L, users.countUsers());
        assertTrue(users.findByNormalizedEmail("admin@example.com").isEmpty());
    }

    private AdminBootstrap bootstrap(String email, String password, boolean reset) {
        CadenceConfig.Admin config = new TestAdminConfig(
                Optional.ofNullable(email),
                Optional.ofNullable(password),
                reset);
        return new AdminBootstrap(
                config,
                users,
                passwords,
                Clock.fixed(NOW, ZoneOffset.UTC),
                new IdGenerator(() -> USER_UUID));
    }

    private UserRecord insertUser(String id, String email, String password, String displayName, String role) {
        UserRecord user = new UserRecord(
                id,
                email,
                passwords.hash(password),
                displayName,
                role,
                "2026-07-11T00:00:00.000Z",
                "2026-07-11T00:00:00.000Z");
        users.insert(user);
        return user;
    }

    private record TestAdminConfig(Optional<String> email, Optional<String> password, boolean reset)
            implements CadenceConfig.Admin {
    }
}
