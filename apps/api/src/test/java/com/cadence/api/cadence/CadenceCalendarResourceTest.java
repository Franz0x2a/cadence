package com.cadence.api.cadence;

import static io.restassured.RestAssured.given;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cadence.api.db.Database;
import com.cadence.api.db.TestDatabaseCleaner;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.inject.Inject;

@QuarkusTest
class CadenceCalendarResourceTest {

    private static final String COOKIE_NAME = "cadence_session";
    private static final String USER_ID = "usr_1";
    private static final String OTHER_USER_ID = "usr_2";
    private static final String USER_TOKEN = "11111111-2222-4333-8444-555555555555";
    private static final String OTHER_TOKEN = "22222222-3333-4444-8555-666666666666";
    private static final String CREATED_AT = "2026-06-01T00:00:00.000Z";
    private static final Set<String> CADENCE_FIELDS = Set.of(
            "id",
            "userId",
            "date",
            "focusText",
            "energyLevel",
            "mood",
            "reviewText",
            "createdAt",
            "updatedAt");

    @Inject
    Database database;

    @BeforeEach
    void setUp() throws Exception {
        TestDatabaseCleaner.clean(database);
        insertUser(USER_ID, "user1@example.com");
        insertUser(OTHER_USER_ID, "user2@example.com");
        insertSession("ses_1", USER_ID, USER_TOKEN);
        insertSession("ses_2", OTHER_USER_ID, OTHER_TOKEN);
    }

    @AfterEach
    void tearDown() throws Exception {
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void allCadenceAndCalendarRoutesRequireAuthentication() {
        given().when().get("/api/cadences/2026-06-23").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().contentType(ContentType.JSON).body("{}")
                .when().put("/api/cadences/2026-06-23").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().when().get("/api/calendar/month?month=2026-06").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
    }

    @Test
    void validatesCadenceDatesAndCalendarMonthsIncludingSupportedYearBounds() {
        for (String date : List.of("not-a-date", "2026-02-31", "0099-12-31")) {
            authenticated(USER_TOKEN).when().get("/api/cadences/{date}", date).then()
                    .statusCode(400).body("error", equalTo("Invalid cadence date"));
            authenticated(USER_TOKEN).contentType(ContentType.JSON).body("{}")
                    .when().put("/api/cadences/{date}", date).then()
                    .statusCode(400).body("error", equalTo("Invalid cadence date"));
        }

        authenticated(USER_TOKEN).when().get("/api/cadences/0100-01-01").then()
                .statusCode(200)
                .body("date", equalTo("0100-01-01"))
                .body("cadence", nullValue());
        authenticated(USER_TOKEN).when().get("/api/cadences/9999-12-31").then()
                .statusCode(200)
                .body("date", equalTo("9999-12-31"))
                .body("cadence", nullValue());

        for (String path : List.of(
                "/api/calendar/month",
                "/api/calendar/month?month=0000-01",
                "/api/calendar/month?month=0099-12",
                "/api/calendar/month?month=2026-6",
                "/api/calendar/month?month=2026-13",
                "/api/calendar/month?month=bad")) {
            authenticated(USER_TOKEN).when().get(path).then()
                    .statusCode(400).body("error", equalTo("Invalid month"));
        }

        authenticated(USER_TOKEN).when().get("/api/calendar/month?month=0100-01").then()
                .statusCode(200).body("days", hasSize(31));
        authenticated(USER_TOKEN).when().get("/api/calendar/month?month=9999-12").then()
                .statusCode(200).body("days", hasSize(31));
    }

    @Test
    void getsOnlyTheCurrentUsersCadenceAndReturnsNullWhenMissing() throws Exception {
        insertCadence(new CadenceSeed(
                "cad_user", USER_ID, "2026-06-23", "Ship the MVP", 4, "focused", "Good progress",
                CREATED_AT, CREATED_AT));
        insertCadence(new CadenceSeed(
                "cad_other", OTHER_USER_ID, "2026-06-24", "Private", 2, "calm", "Other review",
                CREATED_AT, CREATED_AT));

        Response response = authenticated(USER_TOKEN).when().get("/api/cadences/2026-06-23");
        response.then().statusCode(200).body("date", equalTo("2026-06-23"));
        Map<String, Object> cadence = response.jsonPath().getMap("cadence");
        assertEquals(CADENCE_FIELDS, cadence.keySet());
        assertEquals("cad_user", cadence.get("id"));
        assertEquals(USER_ID, cadence.get("userId"));
        assertEquals("Ship the MVP", cadence.get("focusText"));
        assertEquals(4, cadence.get("energyLevel"));

        authenticated(USER_TOKEN).when().get("/api/cadences/2026-06-24").then()
                .statusCode(200)
                .body("date", equalTo("2026-06-24"))
                .body("cadence", nullValue());
        authenticated(USER_TOKEN).when().get("/api/cadences/2026-06-25").then()
                .statusCode(200)
                .body("date", equalTo("2026-06-25"))
                .body("cadence", nullValue());
    }

    @Test
    void emptyPutCreatesACadenceAndBoundaryValuesPreserveTextExactly() throws Exception {
        Response emptyResponse = authenticated(USER_TOKEN).contentType(ContentType.JSON).body("{}")
                .when().put("/api/cadences/2026-06-23");
        emptyResponse.then().statusCode(200);
        Map<String, Object> emptyCadence = emptyResponse.jsonPath().getMap("cadence");
        assertEquals(CADENCE_FIELDS, emptyCadence.keySet());
        assertTrue(((String) emptyCadence.get("id")).matches("^cad_[0-9a-f]{32}$"));
        assertEquals(USER_ID, emptyCadence.get("userId"));
        assertEquals("2026-06-23", emptyCadence.get("date"));
        assertNull(emptyCadence.get("focusText"));
        assertNull(emptyCadence.get("energyLevel"));
        assertNull(emptyCadence.get("mood"));
        assertNull(emptyCadence.get("reviewText"));
        assertNotNull(emptyCadence.get("createdAt"));
        assertNotNull(emptyCadence.get("updatedAt"));

        String focusText = " " + "f".repeat(1998) + " ";
        String mood = "m".repeat(100);
        String reviewText = "r".repeat(10_000);
        String payload = "{\"focusText\":\"%s\",\"energyLevel\":1.0,\"mood\":\"%s\",\"reviewText\":\"%s\"}"
                .formatted(focusText, mood, reviewText);

        authenticated(USER_TOKEN).contentType(ContentType.JSON).body(payload)
                .when().put("/api/cadences/2026-06-23").then()
                .statusCode(200)
                .body("cadence.focusText", equalTo(focusText))
                .body("cadence.energyLevel", equalTo(1))
                .body("cadence.mood", equalTo(mood))
                .body("cadence.reviewText", equalTo(reviewText));

        authenticated(USER_TOKEN).contentType(ContentType.JSON).body("{\"energyLevel\":1e0}")
                .when().put("/api/cadences/2026-06-23").then()
                .statusCode(200).body("cadence.energyLevel", equalTo(1));

        CadenceSeed stored = storedCadence(USER_ID, "2026-06-23");
        assertEquals(focusText, stored.focusText());
        assertEquals(1, stored.energyLevel());
        assertEquals(mood, stored.mood());
        assertEquals(reviewText, stored.reviewText());
        assertEquals(1, cadenceCount(USER_ID));
    }

    @Test
    void partialPutPreservesOmittedFieldsAndExplicitNullClearsOnlySelectedFields() throws Exception {
        insertCadence(new CadenceSeed(
                "cad_user", USER_ID, "2026-06-23", "Before focus", 2, "steady", "Before review",
                CREATED_AT, CREATED_AT));
        insertCadence(new CadenceSeed(
                "cad_other", OTHER_USER_ID, "2026-06-23", "Other focus", 3, "private", "Other review",
                CREATED_AT, CREATED_AT));

        Response response = authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"focusText\":\"  After focus  \",\"energyLevel\":5,\"reviewText\":null}")
                .when().put("/api/cadences/2026-06-23");
        response.then().statusCode(200)
                .body("cadence.id", equalTo("cad_user"))
                .body("cadence.focusText", equalTo("  After focus  "))
                .body("cadence.energyLevel", equalTo(5))
                .body("cadence.mood", equalTo("steady"))
                .body("cadence.reviewText", nullValue())
                .body("cadence.createdAt", equalTo(CREATED_AT));

        CadenceSeed stored = storedCadence(USER_ID, "2026-06-23");
        assertEquals("cad_user", stored.id());
        assertEquals("  After focus  ", stored.focusText());
        assertEquals(5, stored.energyLevel());
        assertEquals("steady", stored.mood());
        assertNull(stored.reviewText());
        assertEquals(CREATED_AT, stored.createdAt());
        assertNotEquals(CREATED_AT, stored.updatedAt());

        CadenceSeed other = storedCadence(OTHER_USER_ID, "2026-06-23");
        assertEquals("Other focus", other.focusText());
        assertEquals(3, other.energyLevel());
        assertEquals("private", other.mood());
        assertEquals("Other review", other.reviewText());
        assertEquals(CREATED_AT, other.updatedAt());
    }

    @Test
    void rejectsMalformedUnknownWrongTypeAndOutOfRangeCadencePayloads() throws Exception {
        List<String> invalidBodies = List.of(
                "{",
                "null",
                "[]",
                "\"not-an-object\"",
                "{\"unexpected\":true}",
                "{\"date\":\"2099-01-01\"}",
                "{\"focusText\":\"%s\"}".formatted("f".repeat(2001)),
                "{\"mood\":\"%s\"}".formatted("m".repeat(101)),
                "{\"reviewText\":\"%s\"}".formatted("r".repeat(10_001)),
                "{\"focusText\":1}",
                "{\"energyLevel\":0}",
                "{\"energyLevel\":6}",
                "{\"energyLevel\":1.5}",
                "{\"energyLevel\":\"1\"}",
                "{\"energyLevel\":true}");

        for (String body : invalidBodies) {
            authenticated(USER_TOKEN).contentType(ContentType.JSON).body(body)
                    .when().put("/api/cadences/2026-06-23").then()
                    .statusCode(400).body("error", equalTo("Invalid cadence payload"));
        }
        assertEquals(0, cadenceCount(USER_ID));
    }

    @Test
    void calendarReturnsEveryDayAndScopesTaskAndCadenceSummaries() throws Exception {
        insertList("list_archived", USER_ID, "Archived", "2026-06-02T00:00:00.000Z");
        insertCadence(new CadenceSeed(
                "cad_10", USER_ID, "2026-06-10", null, null, null, null, CREATED_AT, CREATED_AT));
        insertCadence(new CadenceSeed(
                "cad_other", OTHER_USER_ID, "2026-06-11", null, null, null, null, CREATED_AT, CREATED_AT));

        insertTask("task_open", USER_ID, null, "open", "2026-06-10", null);
        insertTask("task_completed", USER_ID, null, "completed", "2026-06-10", null);
        insertTask("task_archived_list", USER_ID, "list_archived", "open", "2026-06-30", null);
        insertTask("task_deleted", USER_ID, null, "open", "2026-06-10", "2026-06-12T00:00:00.000Z");
        insertTask("task_other", OTHER_USER_ID, null, "open", "2026-06-10", null);
        insertTask("task_outside", USER_ID, null, "open", "2026-07-01", null);
        insertTask("task_no_due_date", USER_ID, null, "open", null, null);

        Response response = authenticated(USER_TOKEN).when().get("/api/calendar/month?month=2026-06");
        response.then().statusCode(200).body("month", equalTo("2026-06")).body("days", hasSize(30));
        List<Map<String, Object>> days = response.jsonPath().getList("days");
        assertEquals(30, days.size());
        for (int index = 0; index < days.size(); index++) {
            assertEquals(LocalDate.of(2026, 6, 1).plusDays(index).toString(), days.get(index).get("date"));
        }
        assertEquals(day("2026-06-01", 0, 0, 0, false), days.get(0));
        assertEquals(day("2026-06-10", 2, 1, 1, true), days.get(9));
        assertEquals(day("2026-06-11", 0, 0, 0, false), days.get(10));
        assertEquals(day("2026-06-30", 1, 0, 1, false), days.get(29));
    }

    @Test
    void calendarReturnsAllLeapYearFebruaryDays() {
        Response response = authenticated(USER_TOKEN).when().get("/api/calendar/month?month=2028-02");
        response.then().statusCode(200).body("days", hasSize(29));
        List<Map<String, Object>> days = response.jsonPath().getList("days");
        assertEquals("2028-02-01", days.get(0).get("date"));
        assertEquals("2028-02-29", days.get(28).get("date"));
        assertFalse((Boolean) days.get(28).get("hasCadence"));
    }

    @Test
    void calendarRepositoryUsesOneTransactionalReadSnapshot() {
        BoundaryDatabase boundaryDatabase = new BoundaryDatabase();
        CalendarRepository repository = new CalendarRepository(boundaryDatabase);

        assertThrows(BoundaryReached.class,
                () -> repository.findMonth(USER_ID, "2026-06-01", "2026-06-30"));

        assertEquals("transaction", boundaryDatabase.boundary);
    }

    private static Map<String, Object> day(
            String date,
            int taskCount,
            int completedTaskCount,
            int openTaskCount,
            boolean hasCadence) {
        return Map.of(
                "date", date,
                "taskCount", taskCount,
                "completedTaskCount", completedTaskCount,
                "openTaskCount", openTaskCount,
                "hasCadence", hasCadence);
    }

    private static io.restassured.specification.RequestSpecification authenticated(String token) {
        return given().cookie(COOKIE_NAME, token);
    }

    private void insertUser(String id, String email) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into users (id, email, password_hash, display_name, role, created_at, updated_at) "
                            + "values (?, ?, 'hash', 'User', 'admin', ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, email);
                statement.setString(3, CREATED_AT);
                statement.setString(4, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertSession(String id, String userId, String token) throws Exception {
        String tokenHash = sha256Hex(token);
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into sessions (id, user_id, token_hash, expires_at, created_at) values (?, ?, ?, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, tokenHash);
                statement.setString(4, "2099-01-01T00:00:00.000Z");
                statement.setString(5, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertList(String id, String userId, String name, String archivedAt) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into lists (id, user_id, name, color, sort_order, archived_at, created_at, updated_at) "
                            + "values (?, ?, ?, null, 1000, ?, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, name);
                statement.setString(4, archivedAt);
                statement.setString(5, CREATED_AT);
                statement.setString(6, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertCadence(CadenceSeed cadence) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                    insert into daily_cadences (
                        id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                statement.setString(1, cadence.id());
                statement.setString(2, cadence.userId());
                statement.setString(3, cadence.date());
                statement.setString(4, cadence.focusText());
                if (cadence.energyLevel() == null) {
                    statement.setNull(5, java.sql.Types.INTEGER);
                } else {
                    statement.setInt(5, cadence.energyLevel());
                }
                statement.setString(6, cadence.mood());
                statement.setString(7, cadence.reviewText());
                statement.setString(8, cadence.createdAt());
                statement.setString(9, cadence.updatedAt());
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertTask(
            String id,
            String userId,
            String listId,
            String status,
            String dueDate,
            String deletedAt) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                    insert into tasks (
                        id, user_id, list_id, title, status, priority, due_date, sort_order,
                        created_at, updated_at, deleted_at
                    ) values (?, ?, ?, ?, ?, 'none', ?, 1000, ?, ?, ?)
                    """)) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, listId);
                statement.setString(4, id);
                statement.setString(5, status);
                statement.setString(6, dueDate);
                statement.setString(7, CREATED_AT);
                statement.setString(8, CREATED_AT);
                statement.setString(9, deletedAt);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private CadenceSeed storedCadence(String userId, String date) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("""
                    select id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
                    from daily_cadences
                    where user_id = ? and date = ?
                    """)) {
                statement.setString(1, userId);
                statement.setString(2, date);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "Expected stored cadence for " + userId + " on " + date);
                    Integer energyLevel = rows.getObject("energy_level") == null
                            ? null
                            : rows.getInt("energy_level");
                    return new CadenceSeed(
                            rows.getString("id"),
                            rows.getString("user_id"),
                            rows.getString("date"),
                            rows.getString("focus_text"),
                            energyLevel,
                            rows.getString("mood"),
                            rows.getString("review_text"),
                            rows.getString("created_at"),
                            rows.getString("updated_at"));
                }
            }
        });
    }

    private long cadenceCount(String userId) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select count(*) from daily_cadences where user_id = ?")) {
                statement.setString(1, userId);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    return rows.getLong(1);
                }
            }
        });
    }

    private static String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
    }

    private record CadenceSeed(
            String id,
            String userId,
            String date,
            String focusText,
            Integer energyLevel,
            String mood,
            String reviewText,
            String createdAt,
            String updatedAt) {
    }

    private static final class BoundaryDatabase extends Database {

        private String boundary;

        @Override
        public <T> T transaction(SqlWork<T> work) {
            boundary = "transaction";
            throw new BoundaryReached();
        }
    }

    private static final class BoundaryReached extends RuntimeException {

        private static final long serialVersionUID = 1L;
    }
}
