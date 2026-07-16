package com.cadence.api.transfer;

import static io.restassured.RestAssured.given;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cadence.api.db.Database;
import com.cadence.api.db.TestDatabaseCleaner;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.inject.Inject;

@QuarkusTest
class ImportExportResourceTest {

    private static final String COOKIE_NAME = "cadence_session";
    private static final String USER_ID = "usr_1";
    private static final String OTHER_USER_ID = "usr_2";
    private static final String USER_TOKEN = "11111111-2222-4333-8444-555555555555";
    private static final String OTHER_TOKEN = "22222222-3333-4444-8555-666666666666";
    private static final String CREATED_AT = "2026-06-01T00:00:00.000Z";
    private static final List<String> DATA_KEYS = List.of(
            "lists",
            "sections",
            "repeatRules",
            "tasks",
            "checklistItems",
            "tags",
            "taskTags",
            "customFieldDefinitions",
            "customFieldValues",
            "reminderDeliveries",
            "dailyCadences");
    private static final List<String> USER_SCOPED_TABLES = List.of(
            "lists",
            "sections",
            "repeat_rules",
            "tasks",
            "checklist_items",
            "tags",
            "custom_field_definitions",
            "custom_field_values",
            "reminder_deliveries",
            "daily_cadences");

    @Inject
    Database database;

    @Inject
    ObjectMapper objectMapper;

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
        dropTrigger("break_import_task_fk");
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void importAndExportRequireAuthentication() throws Exception {
        given().when().get("/api/export").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().contentType(ContentType.JSON).body(objectMapper.writeValueAsString(importRequest(emptyPayload())))
                .when().post("/api/import").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
    }

    @Test
    void exportReturnsAllCurrentUserDataWithoutSecretsAndScopesTaskTagsThroughBothOwners() throws Exception {
        seedFullData(USER_ID, "own");
        seedFullData(OTHER_USER_ID, "other");
        database.transaction(connection -> {
            execute(connection, "insert into task_tags (task_id, tag_id) values (?, ?)", "task_own", "tag_other");
            execute(connection, "insert into task_tags (task_id, tag_id) values (?, ?)", "task_other", "tag_own");
            return null;
        });

        Response response = authenticated(USER_TOKEN).when().get("/api/export");
        response.then().statusCode(200)
                .body("version", equalTo(1))
                .body("userId", equalTo(USER_ID));
        Map<String, Object> body = response.jsonPath().getMap("");
        assertNotNull(body.get("exportedAt"));
        Map<String, Object> data = response.jsonPath().getMap("data");
        assertEquals(Set.copyOf(DATA_KEYS), data.keySet());
        for (String key : DATA_KEYS) {
            List<?> rows = (List<?>) data.get(key);
            assertEquals(1, rows.size(), "Expected one exported row for " + key);
        }
        assertEquals(List.of(Map.of("taskId", "task_own", "tagId", "tag_own")), data.get("taskTags"));
        assertEquals("list_own", response.jsonPath().getString("data.lists[0].id"));
        assertEquals(USER_ID, response.jsonPath().getString("data.tasks[0].userId"));
        assertEquals("task_own", response.jsonPath().getString("data.customFieldValues[0].taskId"));

        String json = response.asString();
        assertFalse(json.contains("passwordHash"));
        assertFalse(json.contains("password_hash"));
        assertFalse(json.contains("tokenHash"));
        assertFalse(json.contains("token_hash"));
        assertFalse(json.contains("\"sessions\""));
        assertFalse(json.contains("\"users\""));
    }

    @Test
    void malformedRowsAndMissingOverwriteConfirmationReturnExactErrorsWithoutMutation() throws Exception {
        seedFullData(USER_ID, "old");

        authenticated(USER_TOKEN).contentType(ContentType.JSON).body("{")
                .when().post("/api/import").then()
                .statusCode(400).body("error", equalTo("Invalid import payload"));

        for (Object request : List.of(
                Map.of(),
                Map.of("overwrite", false, "payload", emptyPayload()),
                Map.of("payload", emptyPayload()))) {
            postImport(request).then().statusCode(400)
                    .body("error", equalTo("Import overwrite confirmation is required"));
        }

        postImport(importRequest(row(
                "version", 2,
                "exportedAt", CREATED_AT,
                "userId", "usr_export",
                "data", Map.of()))).then()
                .statusCode(400).body("error", equalTo("Invalid import payload"));

        Map<String, Object> missingRequiredRow = emptyData();
        missingRequiredRow.put("lists", List.of(Map.of()));
        postImport(importRequest(payload(missingRequiredRow))).then()
                .statusCode(400).body("error", equalTo("Invalid import payload"));

        assertEquals(1, count("lists", "user_id", USER_ID));
        assertEquals(1, count("tasks", "user_id", USER_ID));
    }

    @Test
    void emptyDataObjectClearsOnlyCurrentUserBusinessRowsAndKeepsAuthAndJobs() throws Exception {
        seedFullData(USER_ID, "own");
        seedFullData(OTHER_USER_ID, "other");
        database.transaction(connection -> {
            execute(connection, "insert into task_tags (task_id, tag_id) values (?, ?)", "task_own", "tag_other");
            execute(connection, "insert into task_tags (task_id, tag_id) values (?, ?)", "task_other", "tag_own");
            execute(connection, """
                    insert into import_export_jobs (id, user_id, type, status, summary_json, created_at, finished_at)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """, "job_own", USER_ID, "export", "done", null, CREATED_AT, CREATED_AT);
            return null;
        });

        Response response = postImport(importRequest(emptyPayload()));
        response.then().statusCode(200).body("ok", equalTo(true));
        assertEquals(zeroSummary(), response.jsonPath().getMap("summary"));

        for (String table : USER_SCOPED_TABLES) {
            assertEquals(0, count(table, "user_id", USER_ID), "Expected current-user rows cleared from " + table);
            assertEquals(1, count(table, "user_id", OTHER_USER_ID), "Expected other-user rows preserved in " + table);
        }
        assertEquals(0, taskTagCountTouching(USER_ID));
        assertEquals(1, taskTagCountBetween(OTHER_USER_ID, OTHER_USER_ID));
        assertEquals(2, countAll("users"));
        assertEquals(2, countAll("sessions"));
        assertEquals(1, count("import_export_jobs", "user_id", USER_ID));
    }

    @Test
    void importOverwritesCurrentUserRewritesUserIdsPreservesValuesAndReturnsExactSummary() throws Exception {
        seedFullData(USER_ID, "old");
        seedFullData(OTHER_USER_ID, "other");
        Map<String, Object> importedData = fullImportData("imported", "usr_export");

        Response response = postImport(importRequest(payload(importedData)));
        response.then().statusCode(200).body("ok", equalTo(true));
        assertEquals(oneSummary(), response.jsonPath().getMap("summary"));

        for (String table : USER_SCOPED_TABLES) {
            assertEquals(1, count(table, "user_id", USER_ID), "Expected one imported row in " + table);
            assertEquals(1, count(table, "user_id", OTHER_USER_ID), "Expected other-user row preserved in " + table);
        }
        assertEquals(USER_ID, storedString("lists", "list_imported", "user_id"));
        assertEquals("", storedString("lists", "list_imported", "name"));
        assertEquals(USER_ID, storedString("tasks", "task_imported", "user_id"));
        assertEquals("legacy-status", storedString("tasks", "task_imported", "status"));
        assertEquals("not-a-date", storedString("tasks", "task_imported", "due_date"));
        assertEquals(CREATED_AT, storedString("tasks", "task_imported", "created_at"));
        assertEquals(USER_ID, storedString("custom_field_values", "value_imported", "user_id"));
        assertEquals("not-json", storedString("custom_field_values", "value_imported", "value_json"));
        assertEquals(USER_ID, storedString("daily_cadences", "cadence_imported", "user_id"));
        assertEquals("not-a-date", storedString("daily_cadences", "cadence_imported", "date"));
        assertEquals(9, storedNumber("daily_cadences", "cadence_imported", "energy_level").intValue());
        assertEquals(1, taskTagCountBetween(USER_ID, USER_ID));
        assertTrue(rowExists("task_tags", "task_id", "task_imported", "tag_id", "tag_imported"));
        assertFalse(rowExists("lists", "id", "list_old"));
    }

    @Test
    void relationshipValidationRejectsExternalAndCrossContainerReferencesBeforeDeletingRows() throws Exception {
        seedFullData(USER_ID, "old");
        List<Map<String, Object>> invalidDataSets = new ArrayList<>();

        Map<String, Object> missingList = emptyData();
        missingList.put("sections", List.of(sectionRow("section_bad", "usr_export", "list_missing")));
        invalidDataSets.add(missingList);

        Map<String, Object> sectionMismatch = emptyData();
        sectionMismatch.put("lists", List.of(
                listRow("list_task", "usr_export"),
                listRow("list_section", "usr_export")));
        sectionMismatch.put("sections", List.of(sectionRow("section_other", "usr_export", "list_section")));
        sectionMismatch.put("tasks", List.of(taskRow(
                "task_bad", "usr_export", "list_task", "section_other", null)));
        invalidDataSets.add(sectionMismatch);

        Map<String, Object> fieldMismatch = emptyData();
        fieldMismatch.put("lists", List.of(
                listRow("list_task", "usr_export"),
                listRow("list_field", "usr_export")));
        fieldMismatch.put("tasks", List.of(taskRow("task_bad", "usr_export", "list_task", null, null)));
        fieldMismatch.put("customFieldDefinitions", List.of(
                fieldRow("field_bad", "usr_export", "list_field")));
        fieldMismatch.put("customFieldValues", List.of(row(
                "id", "value_bad",
                "userId", "usr_export",
                "taskId", "task_bad",
                "fieldId", "field_bad",
                "valueJson", "\"bad\"",
                "updatedAt", CREATED_AT)));
        invalidDataSets.add(fieldMismatch);

        Map<String, Object> missingTaskTagTarget = emptyData();
        missingTaskTagTarget.put("tags", List.of(tagRow("tag_only", "usr_export")));
        missingTaskTagTarget.put("taskTags", List.of(row("taskId", "task_missing", "tagId", "tag_only")));
        invalidDataSets.add(missingTaskTagTarget);

        Map<String, Object> missingReminderTask = emptyData();
        missingReminderTask.put("reminderDeliveries", List.of(reminderRow(
                "delivery_bad", "usr_export", "task_missing")));
        invalidDataSets.add(missingReminderTask);

        for (Map<String, Object> invalidData : invalidDataSets) {
            postImport(importRequest(payload(invalidData))).then()
                    .statusCode(400).body("error", equalTo("Invalid import payload"));
            assertTrue(rowExists("lists", "id", "list_old"));
            assertTrue(rowExists("tasks", "id", "task_old"));
        }
    }

    @Test
    void uniqueConstraintFailureReturns400AndRollsBackDeletesAndPartialInserts() throws Exception {
        seedFullData(USER_ID, "old");
        seedFullData(OTHER_USER_ID, "other");
        Map<String, Object> data = emptyData();
        data.put("lists", List.of(
                listRow("list_duplicate", "usr_export"),
                listRow("list_duplicate", "usr_export")));

        postImport(importRequest(payload(data))).then()
                .statusCode(400).body("error", equalTo("Invalid import payload"));

        assertTrue(rowExists("lists", "id", "list_old"));
        assertTrue(rowExists("tasks", "id", "task_old"));
        assertFalse(rowExists("lists", "id", "list_duplicate"));
        assertTrue(rowExists("lists", "id", "list_other"));
    }

    @Test
    void foreignKeyInsertFailureReturns400AndRollsBackTheWholeOverwriteTransaction() throws Exception {
        seedFullData(USER_ID, "old");
        seedFullData(OTHER_USER_ID, "other");
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute("""
                        create trigger break_import_task_fk
                        before insert on tasks
                        begin
                            delete from lists where id = new.list_id;
                        end
                        """);
            }
            return null;
        });
        Map<String, Object> data = emptyData();
        data.put("lists", List.of(listRow("list_imported", "usr_export")));
        data.put("tasks", List.of(taskRow(
                "task_imported", "usr_export", "list_imported", null, null)));

        postImport(importRequest(payload(data))).then()
                .statusCode(400).body("error", equalTo("Invalid import payload"));

        assertTrue(rowExists("lists", "id", "list_old"));
        assertTrue(rowExists("tasks", "id", "task_old"));
        assertFalse(rowExists("lists", "id", "list_imported"));
        assertFalse(rowExists("tasks", "id", "task_imported"));
        assertTrue(rowExists("lists", "id", "list_other"));
    }

    private Response postImport(Object request) throws Exception {
        return authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body(objectMapper.writeValueAsString(request))
                .when().post("/api/import");
    }

    private static io.restassured.specification.RequestSpecification authenticated(String token) {
        return given().cookie(COOKIE_NAME, token);
    }

    private static Map<String, Object> importRequest(Object payload) {
        return row("overwrite", true, "payload", payload);
    }

    private static Map<String, Object> emptyPayload() {
        return row(
                "version", 1,
                "exportedAt", CREATED_AT,
                "userId", "usr_export",
                "data", Map.of());
    }

    private static Map<String, Object> payload(Map<String, Object> data) {
        return row(
                "version", 1,
                "exportedAt", CREATED_AT,
                "userId", "usr_export",
                "data", data);
    }

    private static Map<String, Object> emptyData() {
        Map<String, Object> data = new LinkedHashMap<>();
        for (String key : DATA_KEYS) {
            data.put(key, List.of());
        }
        return data;
    }

    private static Map<String, Object> fullImportData(String suffix, String exportedUserId) {
        String listId = "list_" + suffix;
        String sectionId = "section_" + suffix;
        String repeatId = "repeat_" + suffix;
        String taskId = "task_" + suffix;
        String tagId = "tag_" + suffix;
        String fieldId = "field_" + suffix;
        Map<String, Object> data = emptyData();
        data.put("lists", List.of(listRow(listId, exportedUserId)));
        data.put("sections", List.of(sectionRow(sectionId, exportedUserId, listId)));
        data.put("repeatRules", List.of(row(
                "id", repeatId,
                "userId", exportedUserId,
                "mode", "legacy-mode",
                "frequency", "legacy-frequency",
                "interval", 2,
                "daysOfWeekJson", "not-json",
                "dayOfMonth", 42,
                "isMonthEnd", false,
                "createdAt", CREATED_AT,
                "updatedAt", CREATED_AT)));
        data.put("tasks", List.of(taskRow(taskId, exportedUserId, listId, sectionId, repeatId)));
        data.put("checklistItems", List.of(row(
                "id", "checklist_" + suffix,
                "userId", exportedUserId,
                "taskId", taskId,
                "title", "",
                "checked", true,
                "sortOrder", 1000,
                "createdAt", CREATED_AT,
                "updatedAt", CREATED_AT)));
        data.put("tags", List.of(tagRow(tagId, exportedUserId)));
        data.put("taskTags", List.of(row("taskId", taskId, "tagId", tagId)));
        data.put("customFieldDefinitions", List.of(fieldRow(fieldId, exportedUserId, listId)));
        data.put("customFieldValues", List.of(row(
                "id", "value_" + suffix,
                "userId", exportedUserId,
                "taskId", taskId,
                "fieldId", fieldId,
                "valueJson", "not-json",
                "updatedAt", CREATED_AT)));
        data.put("reminderDeliveries", List.of(reminderRow(
                "delivery_" + suffix, exportedUserId, taskId)));
        data.put("dailyCadences", List.of(row(
                "id", "cadence_" + suffix,
                "userId", exportedUserId,
                "date", "not-a-date",
                "focusText", "  preserve  ",
                "energyLevel", 9,
                "mood", "legacy-mood",
                "reviewText", null,
                "createdAt", CREATED_AT,
                "updatedAt", CREATED_AT)));
        return data;
    }

    private static Map<String, Object> listRow(String id, String userId) {
        return row(
                "id", id,
                "userId", userId,
                "name", "",
                "color", null,
                "sortOrder", 1000,
                "archivedAt", null,
                "createdAt", CREATED_AT,
                "updatedAt", CREATED_AT);
    }

    private static Map<String, Object> sectionRow(String id, String userId, String listId) {
        return row(
                "id", id,
                "userId", userId,
                "listId", listId,
                "name", "",
                "sortOrder", 1000,
                "createdAt", CREATED_AT,
                "updatedAt", CREATED_AT);
    }

    private static Map<String, Object> taskRow(
            String id,
            String userId,
            String listId,
            String sectionId,
            String repeatRuleId) {
        return row(
                "id", id,
                "userId", userId,
                "listId", listId,
                "sectionId", sectionId,
                "title", "",
                "notes", null,
                "status", "legacy-status",
                "priority", "legacy-priority",
                "dueDate", "not-a-date",
                "startAt", "not-a-timestamp",
                "reminderAt", null,
                "completedAt", null,
                "sortOrder", 1000,
                "repeatRuleId", repeatRuleId,
                "createdAt", CREATED_AT,
                "updatedAt", CREATED_AT,
                "deletedAt", null);
    }

    private static Map<String, Object> tagRow(String id, String userId) {
        return row("id", id, "userId", userId, "name", "", "color", null);
    }

    private static Map<String, Object> fieldRow(String id, String userId, String listId) {
        return row(
                "id", id,
                "userId", userId,
                "listId", listId,
                "name", "",
                "type", "legacy-type",
                "optionsJson", "not-json",
                "sortOrder", 1000,
                "createdAt", CREATED_AT,
                "updatedAt", CREATED_AT);
    }

    private static Map<String, Object> reminderRow(String id, String userId, String taskId) {
        return row(
                "id", id,
                "userId", userId,
                "taskId", taskId,
                "reminderAt", "not-a-timestamp",
                "channel", "",
                "status", "legacy-status",
                "attemptCount", 7,
                "lastError", null,
                "sentAt", null,
                "createdAt", CREATED_AT);
    }

    private static Map<String, Object> row(Object... entries) {
        if (entries.length % 2 != 0) {
            throw new IllegalArgumentException("Rows require key/value pairs");
        }
        Map<String, Object> row = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            row.put((String) entries[index], entries[index + 1]);
        }
        return row;
    }

    private static Map<String, Integer> zeroSummary() {
        Map<String, Integer> summary = new LinkedHashMap<>();
        for (String key : DATA_KEYS) {
            summary.put(key, 0);
        }
        return summary;
    }

    private static Map<String, Integer> oneSummary() {
        Map<String, Integer> summary = new LinkedHashMap<>();
        for (String key : DATA_KEYS) {
            summary.put(key, 1);
        }
        return summary;
    }

    private void insertUser(String id, String email) throws Exception {
        database.transaction(connection -> {
            execute(connection, """
                    insert into users (id, email, password_hash, display_name, role, created_at, updated_at)
                    values (?, ?, 'hash', 'User', 'admin', ?, ?)
                    """, id, email, CREATED_AT, CREATED_AT);
            return null;
        });
    }

    private void insertSession(String id, String userId, String token) throws Exception {
        String tokenHash = sha256Hex(token);
        database.transaction(connection -> {
            execute(connection, """
                    insert into sessions (id, user_id, token_hash, expires_at, created_at)
                    values (?, ?, ?, ?, ?)
                    """, id, userId, tokenHash, "2099-01-01T00:00:00.000Z", CREATED_AT);
            return null;
        });
    }

    private void seedFullData(String userId, String suffix) throws Exception {
        String listId = "list_" + suffix;
        String sectionId = "section_" + suffix;
        String repeatId = "repeat_" + suffix;
        String taskId = "task_" + suffix;
        String tagId = "tag_" + suffix;
        String fieldId = "field_" + suffix;
        database.transaction(connection -> {
            execute(connection, """
                    insert into lists (id, user_id, name, color, sort_order, archived_at, created_at, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?)
                    """, listId, userId, "List " + suffix, null, 1000, null, CREATED_AT, CREATED_AT);
            execute(connection, """
                    insert into sections (id, user_id, list_id, name, sort_order, created_at, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """, sectionId, userId, listId, "Section " + suffix, 1000, CREATED_AT, CREATED_AT);
            execute(connection, """
                    insert into repeat_rules (
                        id, user_id, mode, frequency, interval, days_of_week_json, day_of_month,
                        is_month_end, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, repeatId, userId, "after_completion", "daily", 1, null, null, false, CREATED_AT, CREATED_AT);
            execute(connection, """
                    insert into custom_field_definitions (
                        id, user_id, list_id, name, type, options_json, sort_order, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, fieldId, userId, listId, "Field " + suffix, "text", null, 1000, CREATED_AT, CREATED_AT);
            execute(connection, """
                    insert into tasks (
                        id, user_id, list_id, section_id, title, notes, status, priority, due_date,
                        start_at, reminder_at, completed_at, sort_order, repeat_rule_id,
                        created_at, updated_at, deleted_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, taskId, userId, listId, sectionId, "Task " + suffix, null, "open", "none",
                    "2026-06-10", null, "2026-06-10T09:00:00.000Z", null, 1000, repeatId,
                    CREATED_AT, CREATED_AT, null);
            execute(connection, """
                    insert into checklist_items (id, user_id, task_id, title, checked, sort_order, created_at, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?)
                    """, "checklist_" + suffix, userId, taskId, "Item " + suffix, false, 1000, CREATED_AT, CREATED_AT);
            execute(connection, "insert into tags (id, user_id, name, color) values (?, ?, ?, ?)",
                    tagId, userId, "Tag " + suffix, null);
            execute(connection, "insert into task_tags (task_id, tag_id) values (?, ?)", taskId, tagId);
            execute(connection, """
                    insert into custom_field_values (id, user_id, task_id, field_id, value_json, updated_at)
                    values (?, ?, ?, ?, ?, ?)
                    """, "value_" + suffix, userId, taskId, fieldId, "\"value\"", CREATED_AT);
            execute(connection, """
                    insert into reminder_deliveries (
                        id, user_id, task_id, reminder_at, channel, status, attempt_count,
                        last_error, sent_at, created_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, "delivery_" + suffix, userId, taskId, "2026-06-10T09:00:00.000Z",
                    "telegram", "sent", 1, null, "2026-06-10T09:00:01.000Z", CREATED_AT);
            execute(connection, """
                    insert into daily_cadences (
                        id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, "cadence_" + suffix, userId, "2026-06-10", "Focus " + suffix, 4,
                    "steady", "Review " + suffix, CREATED_AT, CREATED_AT);
            return null;
        });
    }

    private long count(String table, String column, String value) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select count(*) from " + table + " where " + column + " = ?")) {
                statement.setString(1, value);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    return rows.getLong(1);
                }
            }
        });
    }

    private long countAll(String table) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.createStatement();
                    var rows = statement.executeQuery("select count(*) from " + table)) {
                assertTrue(rows.next());
                return rows.getLong(1);
            }
        });
    }

    private long taskTagCountTouching(String userId) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("""
                    select count(*)
                    from task_tags tt
                    where exists (select 1 from tasks t where t.id = tt.task_id and t.user_id = ?)
                       or exists (select 1 from tags g where g.id = tt.tag_id and g.user_id = ?)
                    """)) {
                statement.setString(1, userId);
                statement.setString(2, userId);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    return rows.getLong(1);
                }
            }
        });
    }

    private long taskTagCountBetween(String taskUserId, String tagUserId) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("""
                    select count(*)
                    from task_tags tt
                    join tasks t on t.id = tt.task_id
                    join tags g on g.id = tt.tag_id
                    where t.user_id = ? and g.user_id = ?
                    """)) {
                statement.setString(1, taskUserId);
                statement.setString(2, tagUserId);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    return rows.getLong(1);
                }
            }
        });
    }

    private String storedString(String table, String id, String column) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select " + column + " from " + table + " where id = ?")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "Expected " + table + " row " + id);
                    return rows.getString(1);
                }
            }
        });
    }

    private Number storedNumber(String table, String id, String column) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select " + column + " from " + table + " where id = ?")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "Expected " + table + " row " + id);
                    return (Number) rows.getObject(1);
                }
            }
        });
    }

    private boolean rowExists(String table, String column, String value) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select 1 from " + table + " where " + column + " = ? limit 1")) {
                statement.setString(1, value);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        });
    }

    private boolean rowExists(String table, String column1, String value1, String column2, String value2)
            throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select 1 from " + table + " where " + column1 + " = ? and " + column2 + " = ? limit 1")) {
                statement.setString(1, value1);
                statement.setString(2, value2);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        });
    }

    private void dropTrigger(String trigger) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute("drop trigger if exists " + trigger);
            }
            return null;
        });
    }

    private static void execute(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                Object value = values[index];
                if (value instanceof Boolean booleanValue) {
                    statement.setInt(index + 1, booleanValue ? 1 : 0);
                } else {
                    statement.setObject(index + 1, value);
                }
            }
            statement.executeUpdate();
        }
    }

    private static String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
    }
}
