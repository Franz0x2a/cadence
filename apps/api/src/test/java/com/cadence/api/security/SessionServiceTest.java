package com.cadence.api.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cadence.api.db.Database;
import com.cadence.api.db.TestDatabaseCleaner;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
class SessionServiceTest {

    private static final Instant NOW = Instant.parse("2026-06-23T12:34:56.123Z");
    private static final UUID TOKEN_UUID = UUID.fromString("11111111-2222-4333-8444-555555555555");
    private static final UUID ID_UUID = UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");

    @Inject
    Database database;

    @Inject
    UserRepository users;

    @Inject
    SessionRepository sessions;

    @BeforeEach
    void setUp() throws Exception {
        TestDatabaseCleaner.clean(database);
        users.insert(new UserRecord(
                "usr_1",
                "admin@example.com",
                "hash",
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
    void storesOnlyHashedTokensWithFixedMillisecondTimestamps() throws Exception {
        SessionService service = deterministicService();

        CreatedSession created = service.create("usr_1");
        String expectedHash = sha256(TOKEN_UUID.toString());

        assertEquals(TOKEN_UUID.toString(), created.token());
        assertEquals("2026-07-23T12:34:56.123Z", created.expiresAt());
        database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select id, token_hash, created_at, expires_at from sessions where user_id = ?")) {
                statement.setString(1, "usr_1");
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals("ses_aaaaaaaabbbb4ccc8dddeeeeeeeeeeee", rows.getString("id"));
                    assertEquals(expectedHash, rows.getString("token_hash"));
                    assertNotEquals(TOKEN_UUID.toString(), rows.getString("token_hash"));
                    assertEquals("2026-06-23T12:34:56.123Z", rows.getString("created_at"));
                    assertEquals("2026-07-23T12:34:56.123Z", rows.getString("expires_at"));
                }
            }
            return null;
        });
    }

    @Test
    void findsOnlyUnexpiredSessionsAndDeletesByRawToken() throws Exception {
        SessionService service = deterministicService();
        CreatedSession created = service.create("usr_1");

        assertEquals(Optional.of("usr_1"), service.findUserId(created.token()));

        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("update sessions set expires_at = ?")) {
                statement.setString(1, "2026-06-23T12:34:56.123Z");
                statement.executeUpdate();
            }
            return null;
        });
        assertTrue(service.findUserId(created.token()).isEmpty());

        service.delete(created.token());
        boolean sessionExists = database.read(connection -> {
            try (var statement = connection.prepareStatement("select 1 from sessions limit 1");
                    var rows = statement.executeQuery()) {
                return rows.next();
            }
        });
        assertFalse(sessionExists);
    }

    @Test
    void keepsSessionsIsolatedByTokenWithoutSlidingExpiry() throws Exception {
        users.insert(new UserRecord(
                "usr_2",
                "second@example.com",
                "hash",
                "Second User",
                "user",
                "2026-06-23T12:00:00.000Z",
                "2026-06-23T12:00:00.000Z"));
        SessionService firstService = deterministicService();
        CreatedSession first = firstService.create("usr_1");
        SessionService secondService = new SessionService(
                sessions,
                Clock.fixed(NOW, ZoneOffset.UTC),
                queuedUuids(
                        UUID.fromString("22222222-3333-4444-8555-666666666666"),
                        UUID.fromString("bbbbbbbb-cccc-4ddd-8eee-ffffffffffff")));
        CreatedSession second = secondService.create("usr_2");

        assertEquals(Optional.of("usr_1"), firstService.findUserId(first.token()));
        assertEquals(Optional.of("usr_2"), firstService.findUserId(second.token()));
        assertEquals(first.expiresAt(), expiresAt(first.token()));

        firstService.delete(first.token());

        assertTrue(firstService.findUserId(first.token()).isEmpty());
        assertEquals(Optional.of("usr_2"), firstService.findUserId(second.token()));
    }

    @Test
    void redactsRawTokensFromCreatedSessionStrings() {
        CreatedSession session = new CreatedSession(
                "11111111-2222-4333-8444-555555555555",
                "2026-07-23T12:34:56.123Z");

        assertFalse(session.toString().contains(session.token()));
    }

    private SessionService deterministicService() {
        return new SessionService(sessions, Clock.fixed(NOW, ZoneOffset.UTC), queuedUuids(TOKEN_UUID, ID_UUID));
    }

    private String expiresAt(String token) throws Exception {
        String tokenHash = sha256(token);
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select expires_at from sessions where token_hash = ?")) {
                statement.setString(1, tokenHash);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    return rows.getString("expires_at");
                }
            }
        });
    }

    private static Supplier<UUID> queuedUuids(UUID... values) {
        Queue<UUID> queue = new ArrayDeque<>();
        for (UUID value : values) {
            queue.add(value);
        }
        return queue::remove;
    }

    private static String sha256(String value) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(digest);
    }
}
