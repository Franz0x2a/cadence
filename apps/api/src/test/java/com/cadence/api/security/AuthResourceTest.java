package com.cadence.api.security;

import static io.restassured.RestAssured.given;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cadence.api.db.Database;
import com.cadence.api.db.TestDatabaseCleaner;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.NewCookie;
import jakarta.ws.rs.ext.RuntimeDelegate;

@QuarkusTest
class AuthResourceTest {

    private static final String COOKIE_NAME = "cadence_session";
    private static final String EMAIL = "admin@example.com";
    private static final String PASSWORD = "correct horse battery staple";
    private static final String NOW = "2026-07-12T00:00:00.000Z";
    @Inject
    Database database;

    @Inject
    PasswordService passwords;

    @Inject
    UserRepository users;

    @BeforeEach
    void cleanBefore() throws Exception {
        TestDatabaseCleaner.clean(database);
    }

    @AfterEach
    void cleanAfter() throws Exception {
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void rejectsEveryInvalidLoginPayloadWithTheStableErrorContract() {
        String[] invalidBodies = {
                "null",
                "[]",
                "{",
                "{}",
                "{\"email\":17,\"password\":\"secret\"}",
                "{\"email\":\"not-an-email\",\"password\":\"secret\"}",
                "{\"email\":\".admin@example.com\",\"password\":\"secret\"}",
                "{\"email\":\"admin..ops@example.com\",\"password\":\"secret\"}",
                "{\"email\":\"admin@example.123\",\"password\":\"secret\"}",
                "{\"email\":\"a@b.c\",\"password\":\"secret\"}",
                "{\"email\":\"admin@example.com\",\"password\":17}",
                "{\"email\":\"admin@example.com\",\"password\":\"\"}"
        };

        for (String body : invalidBodies) {
            assertInvalidLoginPayload(body);
        }
    }

    @Test
    void rejectsTrailingJsonTokensWithTheStableErrorContract() {
        assertInvalidLoginPayload("{\"email\":\"admin@example.com\",\"password\":\"secret\"} garbage");
        assertInvalidLoginPayload("{\"email\":\"admin@example.com\",\"password\":\"secret\"} {\"extra\":true}");
    }

    @Test
    void rejectsUnknownEmailAndWrongPasswordWithoutCreatingSessions() throws Exception {
        insertUser("usr_admin", EMAIL, PASSWORD, "Administrator", "admin");

        assertInvalidCredentials("missing@example.com", PASSWORD);
        assertInvalidCredentials(EMAIL, "wrong password");
        assertEquals(0L, countRows("sessions"));
    }

    @Test
    void loginReturnsOnlyTheAuthDtoAndCreatesAHashedFixedTtlSessionCookie() throws Exception {
        insertUser("usr_admin", EMAIL, PASSWORD, "Administrator", "admin");
        Instant beforeLogin = Instant.now();

        Response response = login("ADMIN@EXAMPLE.COM", PASSWORD);

        response.then().statusCode(200);
        Map<String, Object> user = response.jsonPath().getMap("user");
        assertEquals(Set.of("id", "email", "displayName", "role"), user.keySet());
        assertEquals(Map.of(
                "id", "usr_admin",
                "email", EMAIL,
                "displayName", "Administrator",
                "role", "admin"), user);

        String token = response.getCookie(COOKIE_NAME);
        assertNotNull(token);
        UUID.fromString(token);

        StoredSession stored = storedSession();
        assertAll(
                () -> assertEquals("usr_admin", stored.userId()),
                () -> assertEquals(sha256Hex(token), stored.tokenHash()),
                () -> assertNotEquals(token, stored.tokenHash()),
                () -> assertEquals(64, stored.tokenHash().length()),
                () -> assertEquals(stored.tokenHash(), stored.tokenHash().toLowerCase(Locale.ROOT)),
                () -> assertEquals(Duration.ofDays(30), Duration.between(
                        Instant.parse(stored.createdAt()), Instant.parse(stored.expiresAt()))));

        String setCookie = response.getHeader("Set-Cookie");
        assertLoginCookie(setCookie, beforeLogin, token);
    }

    @Test
    void meUsesTheNameBoundSessionFilterAndNeverSlidesExpiry() throws Exception {
        insertUser("usr_admin", EMAIL, PASSWORD, "Administrator", "admin");
        String token = login(EMAIL, PASSWORD).getCookie(COOKIE_NAME);
        String expiresBefore = storedSession().expiresAt();

        given()
                .cookie(COOKIE_NAME, token)
                .when()
                .get("/api/auth/me")
                .then()
                .statusCode(200)
                .body("user.id", equalTo("usr_admin"))
                .body("user.email", equalTo(EMAIL))
                .body("user.displayName", equalTo("Administrator"))
                .body("user.role", equalTo("admin"));

        assertEquals(expiresBefore, storedSession().expiresAt());
    }

    @Test
    void meReturnsTheSameUnauthorizedJsonForMissingInvalidExpiredAndOrphanedSessions() throws Exception {
        assertUnauthorizedMe(null);
        assertUnauthorizedMe(UUID.randomUUID().toString());

        insertUser("usr_admin", EMAIL, PASSWORD, "Administrator", "admin");
        String expiredToken = login(EMAIL, PASSWORD).getCookie(COOKIE_NAME);
        updateSessionExpiry("2000-01-01T00:00:00.000Z");
        assertUnauthorizedMe(expiredToken);

        TestDatabaseCleaner.clean(database);
        insertUser("usr_admin", EMAIL, PASSWORD, "Administrator", "admin");
        String orphanedToken = login(EMAIL, PASSWORD).getCookie(COOKIE_NAME);
        orphanSessionUser();
        assertUnauthorizedMe(orphanedToken);
    }

    @Test
    void logoutDeletesAnExistingSessionAndExpiresTheConfiguredCookie() throws Exception {
        insertUser("usr_admin", EMAIL, PASSWORD, "Administrator", "admin");
        String token = login(EMAIL, PASSWORD).getCookie(COOKIE_NAME);
        assertEquals(1L, countRows("sessions"));

        Response response = given()
                .cookie(COOKIE_NAME, token)
                .when()
                .post("/api/auth/logout");

        response.then().statusCode(200).body("ok", equalTo(true));
        assertEquals(0L, countRows("sessions"));
        assertClearedCookie(response.getHeader("Set-Cookie"));
    }

    @Test
    void logoutWithoutACookieIsStillSuccessfulAndClearsTheCookie() {
        Response response = given()
                .when()
                .post("/api/auth/logout");

        response.then().statusCode(200).body("ok", equalTo(true));
        assertClearedCookie(response.getHeader("Set-Cookie"));
    }

    @Test
    void secureCookieRuleOnlyExemptsPlainHttpLoopbackHosts() {
        assertAll(
                () -> assertFalse(AuthResource.shouldUseSecureCookie(URI.create("http://localhost/api/auth/login"))),
                () -> assertFalse(AuthResource.shouldUseSecureCookie(URI.create("http://127.0.0.1/api/auth/login"))),
                () -> assertTrue(AuthResource.shouldUseSecureCookie(URI.create("https://localhost/api/auth/login"))),
                () -> assertTrue(AuthResource.shouldUseSecureCookie(URI.create("http://192.168.1.20/api/auth/login"))),
                () -> assertTrue(AuthResource.shouldUseSecureCookie(URI.create("http://cadence.local/api/auth/login"))));
    }

    private void insertUser(String id, String email, String password, String displayName, String role) {
        users.insert(new UserRecord(id, email, passwords.hash(password), displayName, role, NOW, NOW));
    }

    private static Response login(String email, String password) {
        return given()
                .contentType(ContentType.JSON)
                .body(Map.of("email", email, "password", password))
                .when()
                .post("/api/auth/login");
    }

    private static void assertInvalidCredentials(String email, String password) {
        login(email, password)
                .then()
                .statusCode(401)
                .body("error", equalTo("Invalid email or password"));
    }

    private static void assertInvalidLoginPayload(String body) {
        given()
                .contentType(ContentType.JSON)
                .body(body)
                .when()
                .post("/api/auth/login")
                .then()
                .statusCode(400)
                .body("error", equalTo("Invalid login payload"));
    }

    private static void assertUnauthorizedMe(String token) {
        var request = given();
        if (token != null) {
            request.cookie(COOKIE_NAME, token);
        }
        request.when()
                .get("/api/auth/me")
                .then()
                .statusCode(401)
                .body("error", equalTo("Unauthorized"));
    }

    private void updateSessionExpiry(String expiresAt) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("update sessions set expires_at = ?")) {
                statement.setString(1, expiresAt);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void orphanSessionUser() throws Exception {
        database.read(connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute("PRAGMA foreign_keys = OFF");
                try {
                    statement.executeUpdate("update sessions set user_id = 'usr_missing'");
                } finally {
                    statement.execute("PRAGMA foreign_keys = ON");
                    try (var rows = statement.executeQuery("PRAGMA foreign_keys")) {
                        assertTrue(rows.next(), "expected SQLite foreign_keys status");
                        assertEquals(1, rows.getInt(1), "foreign_keys must be restored before pooling");
                    }
                }
            }
            return null;
        });
    }

    private StoredSession storedSession() throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select user_id, token_hash, expires_at, created_at from sessions limit 1");
                    var rows = statement.executeQuery()) {
                assertTrue(rows.next(), "expected one stored session");
                return new StoredSession(
                        rows.getString("user_id"),
                        rows.getString("token_hash"),
                        rows.getString("expires_at"),
                        rows.getString("created_at"));
            }
        });
    }

    private long countRows(String table) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.createStatement();
                    var rows = statement.executeQuery("select count(*) from " + table)) {
                return rows.next() ? rows.getLong(1) : 0L;
            }
        });
    }

    private static void assertLoginCookie(String setCookie, Instant beforeLogin, String token) {
        assertNotNull(setCookie);
        NewCookie cookie = parseCookie(setCookie);
        assertAll(
                () -> assertEquals(COOKIE_NAME, cookie.getName()),
                () -> assertEquals(token, cookie.getValue()),
                () -> assertEquals(0, cookie.getVersion()),
                () -> assertEquals("/", cookie.getPath()),
                () -> assertTrue(cookie.isHttpOnly()),
                () -> assertFalse(cookie.isSecure()),
                () -> assertEquals(NewCookie.SameSite.LAX, cookie.getSameSite()),
                () -> assertNotNull(cookie.getExpiry()));

        Instant expires = cookie.getExpiry().toInstant();
        Duration untilExpiry = Duration.between(beforeLogin, expires);
        assertTrue(untilExpiry.compareTo(Duration.ofDays(30).minusMinutes(1)) >= 0, setCookie);
        assertTrue(untilExpiry.compareTo(Duration.ofDays(30).plusMinutes(1)) <= 0, setCookie);
    }

    private static void assertClearedCookie(String setCookie) {
        assertNotNull(setCookie);
        NewCookie cookie = parseCookie(setCookie);
        assertAll(
                () -> assertEquals(COOKIE_NAME, cookie.getName()),
                () -> assertEquals("", cookie.getValue()),
                () -> assertEquals(0, cookie.getVersion()),
                () -> assertEquals("/", cookie.getPath()),
                () -> assertEquals(0, cookie.getMaxAge()),
                () -> assertFalse(cookie.isHttpOnly()),
                () -> assertFalse(cookie.isSecure()),
                () -> assertEquals(NewCookie.SameSite.LAX, cookie.getSameSite()));
    }

    private static NewCookie parseCookie(String value) {
        return RuntimeDelegate.getInstance()
                .createHeaderDelegate(NewCookie.class)
                .fromString(value);
    }

    private static String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
    }

    private record StoredSession(String userId, String tokenHash, String expiresAt, String createdAt) {
    }
}
