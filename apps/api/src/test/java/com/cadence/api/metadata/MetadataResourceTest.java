package com.cadence.api.metadata;

import static io.restassured.RestAssured.given;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.MessageDigest;
import java.util.HexFormat;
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
class MetadataResourceTest {

    private static final String COOKIE_NAME = "cadence_session";
    private static final String USER_ID = "usr_1";
    private static final String OTHER_USER_ID = "usr_2";
    private static final String USER_TOKEN = "11111111-2222-4333-8444-555555555555";
    private static final String OTHER_TOKEN = "22222222-3333-4444-8555-666666666666";
    private static final String CREATED_AT = "2026-07-12T00:00:00.000Z";

    @Inject
    Database database;

    @Inject
    SectionRepository sectionRepository;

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
    void listAndSectionRoutesRequireAuthentication() {
        given().when().get("/api/lists").then()
                .statusCode(401)
                .body("error", equalTo("Unauthorized"));
        given().when().get("/api/sections?listId=list_1").then()
                .statusCode(401)
                .body("error", equalTo("Unauthorized"));
    }

    @Test
    void listsReturnOnlyActiveCurrentUserRowsInSortOrderWithCamelCaseFields() throws Exception {
        insertList("list_second", USER_ID, "Second", "#222222", 2000, null);
        insertList("list_first", USER_ID, "First", null, 1000, null);
        insertList("list_archived", USER_ID, "Archived", null, 500, "2026-07-12T01:00:00.000Z");
        insertList("list_other", OTHER_USER_ID, "Other", null, 100, null);

        Response response = authenticated(USER_TOKEN).when().get("/api/lists");

        response.then().statusCode(200);
        assertEquals(2, response.jsonPath().getList("lists").size());
        assertEquals("list_first", response.jsonPath().getString("lists[0].id"));
        assertEquals("list_second", response.jsonPath().getString("lists[1].id"));
        Map<String, Object> first = response.jsonPath().getMap("lists[0]");
        assertEquals(Set.of(
                "id",
                "userId",
                "name",
                "color",
                "sortOrder",
                "archivedAt",
                "createdAt",
                "updatedAt"), first.keySet());
        assertEquals(USER_ID, first.get("userId"));
        assertNull(first.get("archivedAt"));
    }

    @Test
    void createsPatchesAndArchivesListsWithLegacyPayloadSemantics() throws Exception {
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"   \"}")
                .when().post("/api/lists")
                .then().statusCode(400).body("error", equalTo("Invalid list payload"));

        Response created = authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"  Personal  \",\"color\":\"#123456\",\"ignored\":true}")
                .when().post("/api/lists");

        created.then().statusCode(201);
        String listId = created.jsonPath().getString("id");
        assertTrue(listId.matches("list_[0-9a-f]{32}"), listId);
        StoredList list = storedList(listId);
        assertEquals("Personal", list.name());
        assertEquals("#123456", list.color());
        assertTrue(list.sortOrder() > 0);
        assertNull(list.archivedAt());

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"Renamed\"}")
                .when().patch("/api/lists/{id}", listId)
                .then().statusCode(200).body("ok", equalTo(true));
        assertEquals("#123456", storedList(listId).color());

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"color\":null}")
                .when().patch("/api/lists/{id}", listId)
                .then().statusCode(200).body("ok", equalTo(true));
        assertEquals("Renamed", storedList(listId).name());
        assertNull(storedList(listId).color());

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{}")
                .when().patch("/api/lists/{id}", listId)
                .then().statusCode(400).body("error", equalTo("Invalid list payload"));

        authenticated(USER_TOKEN)
                .when().delete("/api/lists/{id}", listId)
                .then().statusCode(200).body("ok", equalTo(true));
        assertNotNull(storedList(listId).archivedAt());
        authenticated(USER_TOKEN).when().get("/api/lists").then()
                .statusCode(200)
                .body("lists.size()", equalTo(0));
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"Again\"}")
                .when().patch("/api/lists/{id}", listId)
                .then().statusCode(404).body("error", equalTo("List not found"));
    }

    @Test
    void listReorderRejectsDuplicatesAndForeignRowsWhileAllowingSubsets() throws Exception {
        insertList("list_1", USER_ID, "One", null, 7000, null);
        insertList("list_2", USER_ID, "Two", null, 8000, null);
        insertList("list_3", USER_ID, "Three", null, 9000, null);
        insertList("list_archived", USER_ID, "Archived", null, 4000, "2026-07-12T01:00:00.000Z");
        insertList("list_other", OTHER_USER_ID, "Other", null, 1000, null);

        assertReorderError("[\"list_1\",\"list_1\"]", 400, "Duplicate ids are not allowed");
        assertReorderError("[\"list_1\",\"list_other\"]", 400,
                "One or more lists do not belong to the current user");
        assertReorderError("[\"list_1\",\"list_archived\"]", 400,
                "One or more lists do not belong to the current user");

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"ids\":[\"list_2\",\"list_1\"]}")
                .when().post("/api/lists/reorder")
                .then().statusCode(200).body("ok", equalTo(true));

        assertEquals(1000L, storedList("list_2").sortOrder());
        assertEquals(2000L, storedList("list_1").sortOrder());
        assertEquals(9000L, storedList("list_3").sortOrder());
    }

    @Test
    void sectionsRequireAnActiveListOwnedByTheCurrentUser() throws Exception {
        insertList("list_active", USER_ID, "Active", null, 1000, null);
        insertList("list_archived", USER_ID, "Archived", null, 2000, "2026-07-12T01:00:00.000Z");
        insertList("list_other", OTHER_USER_ID, "Other", null, 1000, null);

        authenticated(USER_TOKEN).when().get("/api/sections").then()
                .statusCode(400).body("error", equalTo("listId is required"));
        authenticated(USER_TOKEN).when().get("/api/sections?listId=list_archived").then()
                .statusCode(404).body("error", equalTo("List not found"));
        authenticated(USER_TOKEN).when().get("/api/sections?listId=list_other").then()
                .statusCode(404).body("error", equalTo("List not found"));
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"listId\":\"list_archived\",\"name\":\"Blocked\"}")
                .when().post("/api/sections")
                .then().statusCode(404).body("error", equalTo("List not found"));
    }

    @Test
    void sectionRepositoryDoesNotInsertAfterTheParentListIsArchived() throws Exception {
        insertList("list_1", USER_ID, "Personal", null, 1000, null);
        archiveList("list_1");

        sectionRepository.insert(new SectionRepository.SectionRow(
                "sec_blocked",
                USER_ID,
                "list_1",
                "Blocked",
                1000,
                CREATED_AT,
                CREATED_AT));

        assertFalse(sectionExists("sec_blocked"));
    }

    @Test
    void sectionRepositoryDoesNotUpdateAfterTheParentListIsArchived() throws Exception {
        insertList("list_1", USER_ID, "Personal", null, 1000, null);
        insertSection("sec_1", USER_ID, "list_1", "Original", 1000);
        archiveList("list_1");

        sectionRepository.updateName(USER_ID, "sec_1", "Blocked", CREATED_AT);

        assertEquals("Original", storedSection("sec_1").name());
    }

    @Test
    void createsListsUpdatesAndReturnsSectionsWithCamelCaseFields() throws Exception {
        insertList("list_1", USER_ID, "Personal", null, 1000, null);

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"   \"}")
                .when().post("/api/sections")
                .then().statusCode(400).body("error", equalTo("Invalid section payload"));

        Response created = authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"  Work  \"}")
                .when().post("/api/sections");

        created.then().statusCode(201);
        String sectionId = created.jsonPath().getString("id");
        assertTrue(sectionId.matches("sec_[0-9a-f]{32}"), sectionId);

        Response listed = authenticated(USER_TOKEN).when().get("/api/sections?listId=list_1");
        listed.then().statusCode(200).body("sections.size()", equalTo(1));
        Map<String, Object> section = listed.jsonPath().getMap("sections[0]");
        assertEquals(Set.of("id", "userId", "listId", "name", "sortOrder", "createdAt", "updatedAt"),
                section.keySet());
        assertEquals("Work", section.get("name"));
        assertEquals(USER_ID, section.get("userId"));

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"Renamed\"}")
                .when().patch("/api/sections/{id}", sectionId)
                .then().statusCode(200).body("ok", equalTo(true));
        assertEquals("Renamed", storedSection(sectionId).name());

        archiveList("list_1");
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"Blocked\"}")
                .when().patch("/api/sections/{id}", sectionId)
                .then().statusCode(404).body("error", equalTo("Section not found"));
    }

    @Test
    void sectionReorderRejectsDuplicatesAndCrossContainerRowsWhileAllowingSubsets() throws Exception {
        insertList("list_1", USER_ID, "One", null, 1000, null);
        insertList("list_2", USER_ID, "Two", null, 2000, null);
        insertList("list_other", OTHER_USER_ID, "Other", null, 1000, null);
        insertSection("sec_1", USER_ID, "list_1", "One", 7000);
        insertSection("sec_2", USER_ID, "list_1", "Two", 8000);
        insertSection("sec_3", USER_ID, "list_1", "Three", 9000);
        insertSection("sec_other_list", USER_ID, "list_2", "Wrong list", 1000);
        insertSection("sec_other_user", OTHER_USER_ID, "list_other", "Wrong user", 1000);

        assertSectionReorderError("list_1", "[\"sec_1\",\"sec_1\"]", 400,
                "Duplicate ids are not allowed");
        assertSectionReorderError("list_1", "[\"sec_1\",\"sec_other_list\"]", 400,
                "One or more sections do not belong to the current user");
        assertSectionReorderError("list_1", "[\"sec_1\",\"sec_other_user\"]", 400,
                "One or more sections do not belong to the current user");

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"ids\":[\"sec_2\",\"sec_1\"]}")
                .when().post("/api/sections/reorder")
                .then().statusCode(200).body("ok", equalTo(true));

        assertEquals(1000L, storedSection("sec_2").sortOrder());
        assertEquals(2000L, storedSection("sec_1").sortOrder());
        assertEquals(9000L, storedSection("sec_3").sortOrder());
    }

    @Test
    void listAndSectionPayloadsRejectTrailingJsonTokens() throws Exception {
        insertList("list_1", USER_ID, "One", null, 1000, null);

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"Personal\"} {\"extra\":true}")
                .when().post("/api/lists")
                .then().statusCode(400).body("error", equalTo("Invalid list payload"));
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"Work\"} garbage")
                .when().post("/api/sections")
                .then().statusCode(400).body("error", equalTo("Invalid section payload"));
    }

    private static io.restassured.specification.RequestSpecification authenticated(String token) {
        return given().cookie(COOKIE_NAME, token);
    }

    private void assertReorderError(String idsJson, int status, String error) {
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"ids\":" + idsJson + "}")
                .when().post("/api/lists/reorder")
                .then().statusCode(status).body("error", equalTo(error));
    }

    private void assertSectionReorderError(String listId, String idsJson, int status, String error) {
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"listId\":\"" + listId + "\",\"ids\":" + idsJson + "}")
                .when().post("/api/sections/reorder")
                .then().statusCode(status).body("error", equalTo(error));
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

    private void insertList(String id, String userId, String name, String color, long sortOrder, String archivedAt)
            throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into lists (id, user_id, name, color, sort_order, archived_at, created_at, updated_at) "
                            + "values (?, ?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, name);
                statement.setString(4, color);
                statement.setLong(5, sortOrder);
                statement.setString(6, archivedAt);
                statement.setString(7, CREATED_AT);
                statement.setString(8, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertSection(String id, String userId, String listId, String name, long sortOrder) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into sections (id, user_id, list_id, name, sort_order, created_at, updated_at) "
                            + "values (?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, listId);
                statement.setString(4, name);
                statement.setLong(5, sortOrder);
                statement.setString(6, CREATED_AT);
                statement.setString(7, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void archiveList(String id) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "update lists set archived_at = ?, updated_at = ? where id = ?")) {
                statement.setString(1, "2026-07-12T02:00:00.000Z");
                statement.setString(2, "2026-07-12T02:00:00.000Z");
                statement.setString(3, id);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private StoredList storedList(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select id, user_id, name, color, sort_order, archived_at, created_at, updated_at "
                            + "from lists where id = ?")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "expected list " + id);
                    return new StoredList(
                            rows.getString("id"),
                            rows.getString("user_id"),
                            rows.getString("name"),
                            rows.getString("color"),
                            rows.getLong("sort_order"),
                            rows.getString("archived_at"),
                            rows.getString("created_at"),
                            rows.getString("updated_at"));
                }
            }
        });
    }

    private StoredSection storedSection(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select id, user_id, list_id, name, sort_order, created_at, updated_at from sections where id = ?")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "expected section " + id);
                    return new StoredSection(
                            rows.getString("id"),
                            rows.getString("user_id"),
                            rows.getString("list_id"),
                            rows.getString("name"),
                            rows.getLong("sort_order"),
                            rows.getString("created_at"),
                            rows.getString("updated_at"));
                }
            }
        });
    }

    private boolean sectionExists(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("select 1 from sections where id = ? limit 1")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        });
    }

    private static String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
    }

    private record StoredList(
            String id,
            String userId,
            String name,
            String color,
            long sortOrder,
            String archivedAt,
            String createdAt,
            String updatedAt) {
    }

    private record StoredSection(
            String id,
            String userId,
            String listId,
            String name,
            long sortOrder,
            String createdAt,
            String updatedAt) {
    }
}
