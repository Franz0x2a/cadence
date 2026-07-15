package com.cadence.api.tasks;

import static io.restassured.RestAssured.given;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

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
class TaskResourceTest {

    private static final String COOKIE_NAME = "cadence_session";
    private static final String USER_ID = "usr_1";
    private static final String OTHER_USER_ID = "usr_2";
    private static final String USER_TOKEN = "11111111-2222-4333-8444-555555555555";
    private static final String OTHER_TOKEN = "22222222-3333-4444-8555-666666666666";
    private static final String CREATED_AT = "2026-07-15T00:00:00.000Z";
    private static final Set<String> TASK_READ_FIELDS = Set.of(
            "id",
            "title",
            "status",
            "priority",
            "dueDate",
            "listId",
            "sectionId",
            "notes",
            "reminderAt",
            "completedAt",
            "sortOrder");

    @Inject
    Database database;

    @BeforeEach
    void setUp() throws Exception {
        TestDatabaseCleaner.clean(database);
        insertUser(USER_ID, "user1@example.com");
        insertUser(OTHER_USER_ID, "user2@example.com");
        insertSession("ses_1", USER_ID, USER_TOKEN);
        insertSession("ses_2", OTHER_USER_ID, OTHER_TOKEN);
        insertList("list_active", USER_ID, "Active", null);
        insertList("list_second", USER_ID, "Second", null);
        insertList("list_archived", USER_ID, "Archived", "2026-07-15T01:00:00.000Z");
        insertList("list_other", OTHER_USER_ID, "Other", null);
        insertSection("sec_active", USER_ID, "list_active", "Active section");
        insertSection("sec_second", USER_ID, "list_second", "Second section");
        insertSection("sec_other", OTHER_USER_ID, "list_other", "Other section");
    }

    @AfterEach
    void tearDown() throws Exception {
        dropTrigger("fail_repeat_successor");
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void allTaskRoutesRequireAuthentication() {
        given().when().get("/api/tasks").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().contentType(ContentType.JSON).body("{\"title\":\"Task\"}")
                .when().post("/api/tasks").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().contentType(ContentType.JSON).body("{}")
                .when().post("/api/tasks/reorder").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().when().get("/api/tasks/task_1").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().when().post("/api/tasks/task_1/complete").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().when().post("/api/tasks/task_1/reopen").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
        given().when().delete("/api/tasks/task_1").then()
                .statusCode(401).body("error", equalTo("Unauthorized"));
    }

    @Test
    void listsCurrentUserTasksWithLegacyQueryModesOrderingAndExactDtoShape() throws Exception {
        insertTask(task("task_archived_list", USER_ID, "list_archived", null, "Archived list", "open",
                "2026-07-15", 500, null));
        insertTask(task("task_a", USER_ID, "list_active", "sec_active", "Alpha", "open",
                "2026-07-16", 1000, null));
        insertTask(task("task_b", USER_ID, "list_active", "sec_active", "Beta", "open",
                "2026-07-16", 2000, null));
        insertTask(task("task_boundary", USER_ID, "list_active", null, "Boundary", "open",
                "2026-07-21", 3000, null));
        insertTask(task("task_outside", USER_ID, "list_active", null, "Outside", "open",
                "2026-07-22", 4000, null));
        insertTask(task("task_inbox_open", USER_ID, null, null, "Inbox open", "open",
                null, 1000, null));
        insertTask(task("task_inbox_done", USER_ID, null, null, "Inbox done", "completed",
                "2026-07-15", 1000, "2026-07-15T02:00:00.000Z"));
        insertTask(task("task_deleted", USER_ID, null, null, "Deleted", "open",
                "2026-07-15", 100, null).withDeletedAt("2026-07-15T03:00:00.000Z"));
        insertTask(task("task_other", OTHER_USER_ID, "list_other", "sec_other", "Other", "open",
                "2026-07-15", 100, null));

        Response all = authenticated(USER_TOKEN).when().get("/api/tasks");
        all.then().statusCode(200);
        assertEquals(List.of(
                "task_archived_list",
                "task_a",
                "task_b",
                "task_boundary",
                "task_outside",
                "task_inbox_open",
                "task_inbox_done"), all.jsonPath().getList("tasks.id"));
        Map<String, Object> first = all.jsonPath().getMap("tasks[0]");
        assertEquals(TASK_READ_FIELDS, first.keySet());
        assertFalse(first.containsKey("userId"));
        assertFalse(first.containsKey("repeatRuleId"));

        assertTaskIds("/api/tasks?view=inbox", "task_inbox_open", "task_inbox_done");
        assertTaskIds("/api/tasks?view=inbox&date=2026-07-15", "task_inbox_done");
        assertTaskIds("/api/tasks?date=2026-07-15", "task_archived_list", "task_inbox_done");
        assertTaskIds("/api/tasks?view=today&date=2026-07-16", "task_a", "task_b");
        assertTaskIds(
                "/api/tasks?view=upcoming&date=2026-07-15",
                "task_archived_list",
                "task_a",
                "task_b",
                "task_boundary",
                "task_inbox_done");
        assertTaskIds("/api/tasks?listId=list_active", "task_a", "task_b", "task_boundary", "task_outside");
        assertTaskIds("/api/tasks?listId=list_active&date=2026-07-16", "task_a", "task_b");
        assertTaskIds("/api/tasks?view=today&listId=list_active&date=2026-07-16", "task_a", "task_b");

        authenticated(USER_TOKEN).when().get("/api/tasks?listId=list_archived").then()
                .statusCode(404).body("error", equalTo("List not found"));
        authenticated(USER_TOKEN).when().get("/api/tasks?listId=list_other").then()
                .statusCode(404).body("error", equalTo("List not found"));
        authenticated(USER_TOKEN).when().get("/api/tasks?listId=list_missing").then()
                .statusCode(404).body("error", equalTo("List not found"));
    }

    @Test
    void usesApplicationTimezoneForTodayWhenDateIsOmitted() throws Exception {
        String today = LocalDate.now(ZoneId.of("Asia/Shanghai")).toString();
        insertTask(task("task_today", USER_ID, null, null, "Today", "open", today, 1000, null));
        insertTask(task("task_other_day", USER_ID, null, null, "Other day", "open", "2026-01-01", 1000, null));

        assertTaskIds("/api/tasks?view=today", "task_today");
    }

    @Test
    void rejectsInvalidOrUnknownTaskQueriesBeforeReadingTheDatabase() {
        List<String> paths = List.of(
                "/api/tasks?view=",
                "/api/tasks?date=",
                "/api/tasks?view=later",
                "/api/tasks?view=inbox&listId=list_active",
                "/api/tasks?tagId=tag_1",
                "/api/tasks?view=upcoming&foo=bar",
                "/api/tasks?view=today&date=2026-02-31",
                "/api/tasks?listId=");

        for (String path : paths) {
            authenticated(USER_TOKEN).when().get(path).then()
                    .statusCode(400).body("error", equalTo("Invalid task query"));
        }
    }

    @Test
    void returnsOnlyOwnedNonDeletedTaskDetailsWithExactDtoShape() throws Exception {
        insertTask(task("task_detail", USER_ID, "list_active", "sec_active", "Read detail", "open",
                "2026-07-16", 1000, null));
        insertTask(task("task_deleted", USER_ID, null, null, "Deleted", "open",
                null, 1000, null).withDeletedAt("2026-07-15T03:00:00.000Z"));
        insertTask(task("task_other", OTHER_USER_ID, "list_other", "sec_other", "Other", "open",
                null, 1000, null));

        Response response = authenticated(USER_TOKEN).when().get("/api/tasks/task_detail");

        response.then().statusCode(200);
        Map<String, Object> task = response.jsonPath().getMap("task");
        assertEquals(TASK_READ_FIELDS, task.keySet());
        assertEquals("task_detail", task.get("id"));
        assertEquals("Read detail", task.get("title"));
        assertEquals("list_active", task.get("listId"));
        assertEquals("sec_active", task.get("sectionId"));

        for (String id : List.of("task_deleted", "task_other", "task_missing")) {
            authenticated(USER_TOKEN).when().get("/api/tasks/{id}", id).then()
                    .statusCode(404).body("error", equalTo("Task not found"));
        }
    }

    @Test
    void createsTasksWithLegacyNormalizationDefaultsAndIgnoredUnknownFields() throws Exception {
        Response sectionTaskResponse = authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("""
                        {
                          "listId":"list_active",
                          "sectionId":"sec_active",
                          "title":"  Write plan  ",
                          "notes":"Remember this",
                          "dueDate":"2026-07-16",
                          "reminderAt":"2026-07-16T12:30Z",
                          "ignored":true
                        }
                        """)
                .when().post("/api/tasks");

        sectionTaskResponse.then().statusCode(201);
        String sectionTaskId = sectionTaskResponse.jsonPath().getString("id");
        assertTrue(sectionTaskId.matches("task_[0-9a-f]{32}"), sectionTaskId);
        StoredTask sectionTask = storedTask(sectionTaskId);
        assertEquals(USER_ID, sectionTask.userId());
        assertEquals("list_active", sectionTask.listId());
        assertEquals("sec_active", sectionTask.sectionId());
        assertEquals("Write plan", sectionTask.title());
        assertEquals("Remember this", sectionTask.notes());
        assertEquals("open", sectionTask.status());
        assertEquals("none", sectionTask.priority());
        assertEquals("2026-07-16", sectionTask.dueDate());
        assertEquals("2026-07-16T12:30Z", sectionTask.reminderAt());
        assertNull(sectionTask.completedAt());
        assertNull(sectionTask.repeatRuleId());
        assertNull(sectionTask.deletedAt());
        assertTrue(sectionTask.sortOrder() > 0);
        assertNotNull(sectionTask.createdAt());
        assertEquals(sectionTask.createdAt(), sectionTask.updatedAt());

        Response inboxTaskResponse = authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"title\":\"Inbox\"}")
                .when().post("/api/tasks");

        inboxTaskResponse.then().statusCode(201);
        StoredTask inboxTask = storedTask(inboxTaskResponse.jsonPath().getString("id"));
        assertNull(inboxTask.listId());
        assertNull(inboxTask.sectionId());
        assertNull(inboxTask.notes());
        assertNull(inboxTask.dueDate());
        assertNull(inboxTask.reminderAt());

        Response listRootResponse = authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"listId\":\"list_active\",\"sectionId\":null,\"title\":\"List root\",\"priority\":\"high\"}")
                .when().post("/api/tasks");

        listRootResponse.then().statusCode(201);
        StoredTask listRootTask = storedTask(listRootResponse.jsonPath().getString("id"));
        assertEquals("list_active", listRootTask.listId());
        assertNull(listRootTask.sectionId());
        assertEquals("high", listRootTask.priority());
    }

    @Test
    void rejectsInvalidCreatePayloadsWithoutInsertingTasks() throws Exception {
        List<String> bodies = List.of(
                "not-json",
                "[]",
                "{}",
                "{\"title\":\"   \"}",
                "{\"title\":\"" + "t".repeat(301) + "\"}",
                "{\"title\":\"Notes\",\"notes\":\"" + "n".repeat(20_001) + "\"}",
                "{\"title\":\"Notes\",\"notes\":null}",
                "{\"title\":\"Bad date\",\"dueDate\":\"2026-02-31\"}",
                "{\"title\":\"Offset\",\"reminderAt\":\"2026-07-16T20:30:00+08:00\"}",
                "{\"title\":\"Bad priority\",\"priority\":\"urgent\"}",
                "{\"title\":\"Trailing\"} garbage");

        long before = taskCount();
        for (String body : bodies) {
            authenticated(USER_TOKEN)
                    .contentType(ContentType.JSON)
                    .body(body)
                    .when().post("/api/tasks").then()
                    .statusCode(400).body("error", equalTo("Invalid task payload"));
        }
        assertEquals(before, taskCount());
    }

    @Test
    void enforcesActiveOwnedListAndMatchingOwnedSectionWhenCreatingTasks() throws Exception {
        List<CreateFailure> failures = List.of(
                new CreateFailure(
                        "{\"sectionId\":\"sec_active\",\"title\":\"No list\"}",
                        400,
                        "Section must belong to the selected list"),
                new CreateFailure(
                        "{\"listId\":\"list_missing\",\"title\":\"Missing list\"}",
                        404,
                        "List not found"),
                new CreateFailure(
                        "{\"listId\":\"list_archived\",\"title\":\"Archived list\"}",
                        404,
                        "List not found"),
                new CreateFailure(
                        "{\"listId\":\"list_other\",\"title\":\"Other list\"}",
                        404,
                        "List not found"),
                new CreateFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_second\",\"title\":\"Wrong list\"}",
                        400,
                        "Section must belong to the selected list"),
                new CreateFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_other\",\"title\":\"Other section\"}",
                        400,
                        "Section must belong to the selected list"),
                new CreateFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_missing\",\"title\":\"Missing section\"}",
                        400,
                        "Section must belong to the selected list"));

        long before = taskCount();
        for (CreateFailure failure : failures) {
            authenticated(USER_TOKEN)
                    .contentType(ContentType.JSON)
                    .body(failure.body())
                    .when().post("/api/tasks").then()
                    .statusCode(failure.status()).body("error", equalTo(failure.error()));
            assertEquals(before, taskCount());
        }
    }

    @Test
    void reordersEveryNonDeletedTaskInInboxListRootAndSectionContainers() throws Exception {
        insertTask(task("inbox_1", USER_ID, null, null, "Inbox one", "open", null, 7000, null));
        insertTask(task("inbox_2", USER_ID, null, null, "Inbox two", "completed", null, 8000, CREATED_AT));
        insertTask(task("inbox_deleted", USER_ID, null, null, "Inbox deleted", "open", null, 9000, null)
                .withDeletedAt(CREATED_AT));
        insertTask(task("root_1", USER_ID, "list_active", null, "Root one", "open", null, 7000, null));
        insertTask(task("root_2", USER_ID, "list_active", null, "Root two", "open", null, 8000, null));
        insertTask(task("section_1", USER_ID, "list_active", "sec_active", "Section one", "open", null, 7000, null));
        insertTask(task("section_2", USER_ID, "list_active", "sec_active", "Section two", "completed", null, 8000, CREATED_AT));
        insertTask(task("section_deleted", USER_ID, "list_active", "sec_active", "Section deleted", "open", null, 9000, null)
                .withDeletedAt(CREATED_AT));

        assertSuccessfulReorder("""
                {"listId":null,"sectionId":null,"orderedTaskIds":["inbox_2","inbox_1"],"ignored":true}
                """);
        assertSortOrder("inbox_2", 1000);
        assertSortOrder("inbox_1", 2000);
        assertSortOrder("inbox_deleted", 9000);
        assertEquals(storedTask("inbox_1").updatedAt(), storedTask("inbox_2").updatedAt());

        assertSuccessfulReorder("""
                {"listId":"list_active","sectionId":null,"orderedTaskIds":["root_2","root_1"]}
                """);
        assertSortOrder("root_2", 1000);
        assertSortOrder("root_1", 2000);

        assertSuccessfulReorder("""
                {"listId":"list_active","sectionId":"sec_active","orderedTaskIds":["section_2","section_1"]}
                """);
        assertSortOrder("section_2", 1000);
        assertSortOrder("section_1", 2000);
        assertSortOrder("section_deleted", 9000);
        assertEquals(storedTask("section_1").updatedAt(), storedTask("section_2").updatedAt());
    }

    @Test
    void rejectsInvalidForeignDeletedCrossContainerAndPartialReordersAtomically() throws Exception {
        insertTask(task("task_1", USER_ID, "list_active", "sec_active", "One", "open", null, 7000, null));
        insertTask(task("task_2", USER_ID, "list_active", "sec_active", "Two", "completed", null, 8000, CREATED_AT));
        insertTask(task("task_deleted", USER_ID, "list_active", "sec_active", "Deleted", "open", null, 9000, null)
                .withDeletedAt(CREATED_AT));
        insertTask(task("task_other_section", USER_ID, "list_second", "sec_second", "Other section", "open", null, 6000, null));
        insertTask(task("task_other_user", OTHER_USER_ID, "list_other", "sec_other", "Other user", "open", null, 5000, null));

        StoredTask taskOneBefore = storedTask("task_1");
        StoredTask taskTwoBefore = storedTask("task_2");
        StoredTask otherSectionBefore = storedTask("task_other_section");

        List<ReorderFailure> failures = List.of(
                new ReorderFailure("{}", "Invalid reorder payload"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[]}",
                        "Invalid reorder payload"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"\"]}",
                        "Invalid reorder payload"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"task_1\",\"task_2\"]} garbage",
                        "Invalid reorder payload"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"task_1\",\"task_1\"]}",
                        "Duplicate task ids are not allowed"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"task_1\",\"task_other_user\"]}",
                        "One or more tasks do not belong to the current user"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"task_1\",\"task_deleted\"]}",
                        "One or more tasks do not belong to the current user"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"task_1\",\"task_missing\"]}",
                        "One or more tasks do not belong to the current user"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"task_1\",\"task_other_section\"]}",
                        "Tasks must belong to the same list and section"),
                new ReorderFailure(
                        "{\"listId\":\"list_active\",\"sectionId\":\"sec_active\",\"orderedTaskIds\":[\"task_1\"]}",
                        "Reorder must include every task in the section"));

        for (ReorderFailure failure : failures) {
            authenticated(USER_TOKEN)
                    .contentType(ContentType.JSON)
                    .body(failure.body())
                    .when().post("/api/tasks/reorder").then()
                    .statusCode(400).body("error", equalTo(failure.error()));
            assertEquals(taskOneBefore, storedTask("task_1"));
            assertEquals(taskTwoBefore, storedTask("task_2"));
            assertEquals(otherSectionBefore, storedTask("task_other_section"));
        }
    }

    @Test
    void completesReopensAndSoftDeletesNonRepeatingTasks() throws Exception {
        insertTask(task("task_lifecycle", USER_ID, null, null, "Lifecycle", "open", null, 1000, null));
        insertTask(task("task_other_lifecycle", OTHER_USER_ID, "list_other", "sec_other", "Other", "open", null, 1000, null));

        Response completed = authenticated(USER_TOKEN).when().post("/api/tasks/task_lifecycle/complete");

        completed.then().statusCode(200);
        assertEquals("task_lifecycle", completed.jsonPath().getString("id"));
        assertNull(completed.jsonPath().get("nextTaskId"));
        assertTrue(completed.asString().contains("\"nextTaskId\":null"));
        StoredTask completedTask = storedTask("task_lifecycle");
        assertEquals("completed", completedTask.status());
        assertNotNull(completedTask.completedAt());
        assertEquals(completedTask.completedAt(), completedTask.updatedAt());

        authenticated(USER_TOKEN).when().post("/api/tasks/task_lifecycle/complete").then()
                .statusCode(400).body("error", equalTo("Task is already completed"));

        authenticated(USER_TOKEN).when().post("/api/tasks/task_lifecycle/reopen").then()
                .statusCode(200).body("ok", equalTo(true));
        assertEquals("open", storedTask("task_lifecycle").status());
        assertNull(storedTask("task_lifecycle").completedAt());
        authenticated(USER_TOKEN).when().post("/api/tasks/task_lifecycle/reopen").then()
                .statusCode(200).body("ok", equalTo(true));

        authenticated(USER_TOKEN).when().delete("/api/tasks/task_lifecycle").then()
                .statusCode(200).body("ok", equalTo(true));
        assertNotNull(storedTask("task_lifecycle").deletedAt());
        authenticated(USER_TOKEN).when().get("/api/tasks/task_lifecycle").then()
                .statusCode(404).body("error", equalTo("Task not found"));
        authenticated(USER_TOKEN).when().post("/api/tasks/task_lifecycle/complete").then()
                .statusCode(404).body("error", equalTo("Task not found"));
        authenticated(USER_TOKEN).when().post("/api/tasks/task_lifecycle/reopen").then()
                .statusCode(404).body("error", equalTo("Task not found"));
        authenticated(USER_TOKEN).when().delete("/api/tasks/task_lifecycle").then()
                .statusCode(404).body("error", equalTo("Task not found"));

        for (String id : List.of("task_missing", "task_other_lifecycle")) {
            authenticated(USER_TOKEN).when().post("/api/tasks/{id}/complete", id).then()
                    .statusCode(404).body("error", equalTo("Task not found"));
            authenticated(USER_TOKEN).when().post("/api/tasks/{id}/reopen", id).then()
                    .statusCode(404).body("error", equalTo("Task not found"));
            authenticated(USER_TOKEN).when().delete("/api/tasks/{id}", id).then()
                    .statusCode(404).body("error", equalTo("Task not found"));
        }
    }

    @Test
    void completesRepeatingTasksWithOneLimitedByScheduleSuccessor() throws Exception {
        insertRepeatRule(new RepeatRuleSeed(
                "rr_schedule", USER_ID, "by_schedule", "daily", 7, null, null, false));
        insertTask(task(
                "task_repeat",
                USER_ID,
                "list_active",
                "sec_active",
                "Water plants",
                "open",
                "2026-07-10",
                1000,
                null)
                .withStartAt("2026-07-10T08:00:00Z")
                .withReminderAt("2026-07-10T09:00:00Z")
                .withRepeatRuleId("rr_schedule"));
        insertTaskRelations("task_repeat");

        Response response = authenticated(USER_TOKEN).when().post("/api/tasks/task_repeat/complete");

        response.then().statusCode(200);
        assertEquals("task_repeat", response.jsonPath().getString("id"));
        String nextTaskId = response.jsonPath().getString("nextTaskId");
        assertTrue(nextTaskId.matches("task_[0-9a-f]{32}"), nextTaskId);

        StoredTask original = storedTask("task_repeat");
        StoredTask successor = storedTask(nextTaskId);
        assertEquals("completed", original.status());
        assertNotNull(original.completedAt());
        assertEquals(USER_ID, successor.userId());
        assertEquals("list_active", successor.listId());
        assertEquals("sec_active", successor.sectionId());
        assertEquals("Water plants", successor.title());
        assertEquals("Notes", successor.notes());
        assertEquals("open", successor.status());
        assertEquals("low", successor.priority());
        assertEquals("2026-07-17", successor.dueDate());
        assertNull(successor.startAt());
        assertNull(successor.reminderAt());
        assertNull(successor.completedAt());
        assertEquals("rr_schedule", successor.repeatRuleId());
        assertEquals(original.completedAt(), successor.createdAt());
        assertEquals(successor.createdAt(), successor.updatedAt());
        assertNull(successor.deletedAt());
        assertEquals(0, relatedCount("task_tags", "task_id", nextTaskId));
        assertEquals(0, relatedCount("checklist_items", "task_id", nextTaskId));

        authenticated(USER_TOKEN).when().post("/api/tasks/task_repeat/complete").then()
                .statusCode(400).body("error", equalTo("Task is already completed"));
        assertEquals(2, taskCount());
        authenticated(USER_TOKEN).when().post("/api/tasks/task_repeat/reopen").then()
                .statusCode(400).body("error", equalTo("Repeating tasks cannot be reopened after completion"));
    }

    @Test
    void validatesDatabaseRepeatRulesBeforeChangingTheOriginalTask() throws Exception {
        List<RepeatRuleSeed> invalidRules = List.of(
                new RepeatRuleSeed("rr_mode", USER_ID, "unknown", "daily", 1, null, null, false),
                new RepeatRuleSeed("rr_frequency", USER_ID, "by_schedule", "unknown", 1, null, null, false),
                new RepeatRuleSeed("rr_zero", USER_ID, "by_schedule", "daily", 0, null, null, false),
                new RepeatRuleSeed("rr_large", USER_ID, "by_schedule", "daily", 366, null, null, false),
                new RepeatRuleSeed("rr_days_json", USER_ID, "by_schedule", "weekly", 1, "not json", null, false),
                new RepeatRuleSeed("rr_days_type", USER_ID, "by_schedule", "weekly", 1, "[\"bad\"]", null, false),
                new RepeatRuleSeed("rr_days_range", USER_ID, "by_schedule", "weekly", 1, "[7]", null, false),
                new RepeatRuleSeed("rr_day_month", USER_ID, "by_schedule", "monthly", 1, null, 0, false));

        for (RepeatRuleSeed rule : invalidRules) {
            insertRepeatRule(rule);
            String taskId = "task_" + rule.id();
            insertTask(task(taskId, USER_ID, null, null, "Invalid rule", "open", "2026-07-15", 1000, null)
                    .withRepeatRuleId(rule.id()));
            StoredTask before = storedTask(taskId);

            authenticated(USER_TOKEN).when().post("/api/tasks/{id}/complete", taskId).then()
                    .statusCode(400).body("error", equalTo("Invalid repeat rule"));

            assertEquals(before, storedTask(taskId));
        }
        assertEquals(invalidRules.size(), taskCount());
    }

    @Test
    void rejectsTrailingTokensInStoredRepeatRuleDays() throws Exception {
        assertInvalidStoredRepeatRule(new RepeatRuleSeed(
                "rr_days_trailing", USER_ID, "by_schedule", "weekly", 1, "[1] garbage", null, false));
    }

    @Test
    void rejectsFractionalStoredRepeatRuleInterval() throws Exception {
        assertInvalidStoredRepeatRule(new RepeatRuleSeed(
                "rr_fractional_interval", USER_ID, "by_schedule", "daily", 1.5, null, null, false));
    }

    @Test
    void rejectsFractionalStoredRepeatRuleDayOfMonth() throws Exception {
        assertInvalidStoredRepeatRule(new RepeatRuleSeed(
                "rr_fractional_day_month", USER_ID, "by_schedule", "monthly", 1, null, 1.5, false));
    }

    @Test
    void rejectsOutOfRangeStoredRepeatRuleMonthEndFlag() throws Exception {
        assertInvalidStoredRepeatRule(new RepeatRuleSeed(
                "rr_month_end_two", USER_ID, "by_schedule", "monthly", 1, null, null, 2));
    }

    @Test
    void rejectsFractionalStoredRepeatRuleMonthEndFlag() throws Exception {
        assertInvalidStoredRepeatRule(new RepeatRuleSeed(
                "rr_month_end_fractional", USER_ID, "by_schedule", "monthly", 1, null, null, 1.5));
    }

    @Test
    void completesNormallyWithoutASuccessorWhenTheRepeatRuleBelongsToAnotherUser() throws Exception {
        insertRepeatRule(new RepeatRuleSeed(
                "rr_other_owned", OTHER_USER_ID, "by_schedule", "daily", 1, null, null, false));
        insertTask(task("task_other_rule", USER_ID, null, null, "Other rule", "open", "2026-07-15", 1000, null)
                .withRepeatRuleId("rr_other_owned"));

        Response response = authenticated(USER_TOKEN).when().post("/api/tasks/task_other_rule/complete");

        response.then().statusCode(200);
        assertNull(response.jsonPath().get("nextTaskId"));
        assertEquals("completed", storedTask("task_other_rule").status());
        assertEquals(1, taskCount());
    }

    @Test
    void usesTheApplicationTimezoneCompletionDateForAfterCompletionRules() throws Exception {
        insertRepeatRule(new RepeatRuleSeed(
                "rr_after", USER_ID, "after_completion", "daily", 1, null, null, false));
        insertTask(task("task_after", USER_ID, null, null, "After completion", "open", "2000-01-01", 1000, null)
                .withRepeatRuleId("rr_after"));
        LocalDate before = LocalDate.now(ZoneId.of("Asia/Shanghai"));

        Response response = authenticated(USER_TOKEN).when().post("/api/tasks/task_after/complete");

        LocalDate after = LocalDate.now(ZoneId.of("Asia/Shanghai"));
        response.then().statusCode(200);
        StoredTask successor = storedTask(response.jsonPath().getString("nextTaskId"));
        assertTrue(
                before.plusDays(1).toString().equals(successor.dueDate())
                        || after.plusDays(1).toString().equals(successor.dueDate()),
                successor.dueDate());
        assertFalse("2000-01-02".equals(successor.dueDate()));
    }

    @Test
    void conditionallyCompletesARepeatingTaskOnlyOnceAcrossConcurrentRequests() throws Exception {
        insertRepeatRule(new RepeatRuleSeed(
                "rr_concurrent", USER_ID, "by_schedule", "daily", 1, null, null, false));
        insertTask(task("task_concurrent", USER_ID, null, null, "Concurrent", "open", "2026-07-15", 1000, null)
                .withRepeatRuleId("rr_concurrent"));
        CountDownLatch start = new CountDownLatch(1);

        List<Integer> statuses = new ArrayList<>();
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<Response> first = executor.submit(() -> {
                start.await();
                return authenticated(USER_TOKEN).when().post("/api/tasks/task_concurrent/complete");
            });
            Future<Response> second = executor.submit(() -> {
                start.await();
                return authenticated(USER_TOKEN).when().post("/api/tasks/task_concurrent/complete");
            });
            start.countDown();
            statuses.add(first.get().statusCode());
            statuses.add(second.get().statusCode());
        }

        Collections.sort(statuses);
        assertEquals(List.of(200, 400), statuses);
        assertEquals(2, taskCount());
    }

    @Test
    void rollsBackTheOriginalCompletionWhenSuccessorInsertionFails() throws Exception {
        insertRepeatRule(new RepeatRuleSeed(
                "rr_fail", USER_ID, "by_schedule", "daily", 1, null, null, false));
        insertTask(task("task_fail", USER_ID, null, null, "Rollback", "open", "2026-07-15", 1000, null)
                .withRepeatRuleId("rr_fail"));
        StoredTask before = storedTask("task_fail");
        createFailingSuccessorTrigger();

        authenticated(USER_TOKEN).when().post("/api/tasks/task_fail/complete").then()
                .statusCode(500);

        assertEquals(before, storedTask("task_fail"));
        assertEquals(1, taskCount());
    }

    private void assertSuccessfulReorder(String body) {
        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body(body)
                .when().post("/api/tasks/reorder").then()
                .statusCode(200).body("ok", equalTo(true));
    }

    private void assertSortOrder(String taskId, long expected) throws Exception {
        assertEquals(expected, storedTask(taskId).sortOrder());
    }

    private void assertTaskIds(String path, String... expectedIds) {
        Response response = authenticated(USER_TOKEN).when().get(path);
        response.then().statusCode(200);
        assertEquals(List.of(expectedIds), response.jsonPath().getList("tasks.id"));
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

    private void insertSection(String id, String userId, String listId, String name) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into sections (id, user_id, list_id, name, sort_order, created_at, updated_at) "
                            + "values (?, ?, ?, ?, 1000, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, listId);
                statement.setString(4, name);
                statement.setString(5, CREATED_AT);
                statement.setString(6, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertTask(TaskSeed task) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                    insert into tasks (
                        id, user_id, list_id, section_id, title, notes, status, priority,
                        due_date, start_at, reminder_at, completed_at, sort_order, repeat_rule_id,
                        created_at, updated_at, deleted_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                statement.setString(1, task.id());
                statement.setString(2, task.userId());
                statement.setString(3, task.listId());
                statement.setString(4, task.sectionId());
                statement.setString(5, task.title());
                statement.setString(6, task.notes());
                statement.setString(7, task.status());
                statement.setString(8, task.priority());
                statement.setString(9, task.dueDate());
                statement.setString(10, task.startAt());
                statement.setString(11, task.reminderAt());
                statement.setString(12, task.completedAt());
                statement.setLong(13, task.sortOrder());
                statement.setString(14, task.repeatRuleId());
                statement.setString(15, CREATED_AT);
                statement.setString(16, CREATED_AT);
                statement.setString(17, task.deletedAt());
                statement.executeUpdate();
            }
            return null;
        });
    }

    private StoredTask storedTask(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("""
                    select user_id, list_id, section_id, title, notes, status, priority, due_date, start_at,
                           reminder_at, completed_at, sort_order, repeat_rule_id, created_at, updated_at, deleted_at
                    from tasks where id = ?
                    """)) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "Expected stored task " + id);
                    return new StoredTask(
                            rows.getString("user_id"),
                            rows.getString("list_id"),
                            rows.getString("section_id"),
                            rows.getString("title"),
                            rows.getString("notes"),
                            rows.getString("status"),
                            rows.getString("priority"),
                            rows.getString("due_date"),
                            rows.getString("start_at"),
                            rows.getString("reminder_at"),
                            rows.getString("completed_at"),
                            rows.getLong("sort_order"),
                            rows.getString("repeat_rule_id"),
                            rows.getString("created_at"),
                            rows.getString("updated_at"),
                            rows.getString("deleted_at"));
                }
            }
        });
    }

    private long taskCount() throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("select count(*) from tasks");
                    var rows = statement.executeQuery()) {
                rows.next();
                return rows.getLong(1);
            }
        });
    }

    private void insertRepeatRule(RepeatRuleSeed rule) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement("""
                    insert into repeat_rules (
                        id, user_id, mode, frequency, interval, days_of_week_json,
                        day_of_month, is_month_end, created_at, updated_at
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """)) {
                statement.setString(1, rule.id());
                statement.setString(2, rule.userId());
                statement.setString(3, rule.mode());
                statement.setString(4, rule.frequency());
                statement.setObject(5, rule.interval());
                statement.setString(6, rule.daysOfWeekJson());
                statement.setObject(7, rule.dayOfMonth());
                statement.setObject(8, rule.isMonthEnd());
                statement.setString(9, CREATED_AT);
                statement.setString(10, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void assertInvalidStoredRepeatRule(RepeatRuleSeed rule) throws Exception {
        insertRepeatRule(rule);
        String taskId = "task_" + rule.id();
        insertTask(task(taskId, USER_ID, null, null, "Invalid rule", "open", "2026-07-15", 1000, null)
                .withRepeatRuleId(rule.id()));
        StoredTask before = storedTask(taskId);
        long taskCountBefore = taskCount();

        authenticated(USER_TOKEN).when().post("/api/tasks/{id}/complete", taskId).then()
                .statusCode(400).body("error", equalTo("Invalid repeat rule"));

        assertEquals(before, storedTask(taskId));
        assertEquals(taskCountBefore, taskCount());
    }

    private void insertTaskRelations(String taskId) throws Exception {
        database.transaction(connection -> {
            try (var tag = connection.prepareStatement(
                    "insert into tags (id, user_id, name, color) values ('tag_1', ?, 'Tag', null)");
                    var taskTag = connection.prepareStatement(
                            "insert into task_tags (task_id, tag_id) values (?, 'tag_1')");
                    var checklist = connection.prepareStatement("""
                            insert into checklist_items (
                                id, user_id, task_id, title, checked, sort_order, created_at, updated_at
                            ) values ('check_1', ?, ?, 'Check', false, 1000, ?, ?)
                            """)) {
                tag.setString(1, USER_ID);
                tag.executeUpdate();
                taskTag.setString(1, taskId);
                taskTag.executeUpdate();
                checklist.setString(1, USER_ID);
                checklist.setString(2, taskId);
                checklist.setString(3, CREATED_AT);
                checklist.setString(4, CREATED_AT);
                checklist.executeUpdate();
            }
            return null;
        });
    }

    private long relatedCount(String table, String column, String taskId) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select count(*) from " + table + " where " + column + " = ?")) {
                statement.setString(1, taskId);
                try (var rows = statement.executeQuery()) {
                    rows.next();
                    return rows.getLong(1);
                }
            }
        });
    }

    private void createFailingSuccessorTrigger() throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        create trigger fail_repeat_successor
                        before insert on tasks
                        when new.repeat_rule_id = 'rr_fail'
                        begin
                            select raise(abort, 'forced successor failure');
                        end
                        """);
            }
            return null;
        });
    }

    private void dropTrigger(String name) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("drop trigger if exists " + name);
            }
            return null;
        });
    }

    private static TaskSeed task(
            String id,
            String userId,
            String listId,
            String sectionId,
            String title,
            String status,
            String dueDate,
            long sortOrder,
            String completedAt) {
        return new TaskSeed(
                id,
                userId,
                listId,
                sectionId,
                title,
                "Notes",
                status,
                "low",
                dueDate,
                null,
                null,
                completedAt,
                sortOrder,
                null,
                null);
    }

    private static String sha256Hex(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(UTF_8)));
    }

    private record CreateFailure(String body, int status, String error) {
    }

    private record ReorderFailure(String body, String error) {
    }

    private record RepeatRuleSeed(
            String id,
            String userId,
            String mode,
            String frequency,
            Number interval,
            String daysOfWeekJson,
            Number dayOfMonth,
            Object isMonthEnd) {
    }

    private record StoredTask(
            String userId,
            String listId,
            String sectionId,
            String title,
            String notes,
            String status,
            String priority,
            String dueDate,
            String startAt,
            String reminderAt,
            String completedAt,
            long sortOrder,
            String repeatRuleId,
            String createdAt,
            String updatedAt,
            String deletedAt) {
    }

    private record TaskSeed(
            String id,
            String userId,
            String listId,
            String sectionId,
            String title,
            String notes,
            String status,
            String priority,
            String dueDate,
            String startAt,
            String reminderAt,
            String completedAt,
            long sortOrder,
            String repeatRuleId,
            String deletedAt) {

        private TaskSeed withDeletedAt(String value) {
            return new TaskSeed(
                    id,
                    userId,
                    listId,
                    sectionId,
                    title,
                    notes,
                    status,
                    priority,
                    dueDate,
                    startAt,
                    reminderAt,
                    completedAt,
                    sortOrder,
                    repeatRuleId,
                    value);
        }

        private TaskSeed withStartAt(String value) {
            return new TaskSeed(
                    id,
                    userId,
                    listId,
                    sectionId,
                    title,
                    notes,
                    status,
                    priority,
                    dueDate,
                    value,
                    reminderAt,
                    completedAt,
                    sortOrder,
                    repeatRuleId,
                    deletedAt);
        }

        private TaskSeed withReminderAt(String value) {
            return new TaskSeed(
                    id,
                    userId,
                    listId,
                    sectionId,
                    title,
                    notes,
                    status,
                    priority,
                    dueDate,
                    startAt,
                    value,
                    completedAt,
                    sortOrder,
                    repeatRuleId,
                    deletedAt);
        }

        private TaskSeed withRepeatRuleId(String value) {
            return new TaskSeed(
                    id,
                    userId,
                    listId,
                    sectionId,
                    title,
                    notes,
                    status,
                    priority,
                    dueDate,
                    startAt,
                    reminderAt,
                    completedAt,
                    sortOrder,
                    value,
                    deletedAt);
        }
    }
}
