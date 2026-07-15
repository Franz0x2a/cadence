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

    @Test
    void tagRoutesRequireAuthentication() {
        given().when().get("/api/tags").then()
                .statusCode(401)
                .body("error", equalTo("Unauthorized"));
    }

    @Test
    void listsAndCreatesCurrentUserTagsWithLegacyFields() throws Exception {
        insertTag("tag_zulu", USER_ID, "Zulu", "#222222");
        insertTag("tag_alpha", USER_ID, "Alpha", null);
        insertTag("tag_other", OTHER_USER_ID, "Other", "#999999");

        Response listed = authenticated(USER_TOKEN).when().get("/api/tags");

        listed.then().statusCode(200);
        assertEquals(2, listed.jsonPath().getList("tags").size());
        assertEquals("tag_alpha", listed.jsonPath().getString("tags[0].id"));
        assertEquals("tag_zulu", listed.jsonPath().getString("tags[1].id"));
        Map<String, Object> first = listed.jsonPath().getMap("tags[0]");
        assertEquals(Set.of("id", "userId", "name", "color"), first.keySet());
        assertEquals(USER_ID, first.get("userId"));
        assertNull(first.get("color"));

        Response created = authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"  Focus  \",\"color\":\"#123456\",\"ignored\":true}")
                .when().post("/api/tags");

        created.then().statusCode(201);
        String tagId = created.jsonPath().getString("id");
        assertTrue(tagId.matches("tag_[0-9a-f]{32}"), tagId);
        StoredTag tag = storedTag(tagId);
        assertEquals(USER_ID, tag.userId());
        assertEquals("Focus", tag.name());
        assertEquals("#123456", tag.color());
    }

    @Test
    void tagPatchValidatesFindsOwnedRowsAndClearsOmittedColor() throws Exception {
        insertTag("tag_1", USER_ID, "Original", "#123456");

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"   \"}")
                .when().patch("/api/tags/tag_1")
                .then().statusCode(400).body("error", equalTo("Invalid tag payload"));

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"Missing\"}")
                .when().patch("/api/tags/tag_missing")
                .then().statusCode(404).body("error", equalTo("Tag not found"));

        authenticated(USER_TOKEN)
                .contentType(ContentType.JSON)
                .body("{\"name\":\"  Renamed  \"}")
                .when().patch("/api/tags/tag_1")
                .then().statusCode(200).body("ok", equalTo(true));

        StoredTag tag = storedTag("tag_1");
        assertEquals("Renamed", tag.name());
        assertNull(tag.color());
    }

    @Test
    void tagDeleteProtectsAnyTaskTagReferenceAndDeletesOnlyOwnedRows() throws Exception {
        insertTag("tag_referenced", USER_ID, "Referenced", null);
        insertTag("tag_owned", USER_ID, "Owned", null);
        insertTag("tag_other", OTHER_USER_ID, "Other", null);
        insertTask("task_other", OTHER_USER_ID);
        insertTaskTag("task_other", "tag_referenced");

        authenticated(USER_TOKEN).when().delete("/api/tags/tag_referenced").then()
                .statusCode(409)
                .body("error", equalTo("Tag is in use"));
        assertTrue(tagExists("tag_referenced"));

        authenticated(USER_TOKEN).when().delete("/api/tags/tag_other").then()
                .statusCode(404)
                .body("error", equalTo("Tag not found"));
        assertTrue(tagExists("tag_other"));

        authenticated(USER_TOKEN).when().delete("/api/tags/tag_owned").then()
                .statusCode(200)
                .body("ok", equalTo(true));
        assertFalse(tagExists("tag_owned"));
    }

    @Test
    void tagDeleteMapsForeignKeyRaceToInUse() throws Exception {
        insertTag("tag_race", USER_ID, "Race", null);
        insertTask("task_1", USER_ID);
        createTagDeleteReferenceTrigger();

        try {
            authenticated(USER_TOKEN).when().delete("/api/tags/tag_race").then()
                    .statusCode(409)
                    .body("error", equalTo("Tag is in use"));
            assertTrue(tagExists("tag_race"));
        } finally {
            dropTagDeleteReferenceTrigger();
        }
    }

    @Test
    void customFieldRoutesRequireAuthentication() {
        given().when().get("/api/custom-fields?listId=list_1").then()
                .statusCode(401)
                .body("error", equalTo("Unauthorized"));
    }

    @Test
    void customFieldsRequireAnActiveOwnedListAndReturnLegacyRows() throws Exception {
        insertList("list_1", USER_ID, "Active", null, 1000, null);
        insertList("list_archived", USER_ID, "Archived", null, 2000, "2026-07-12T01:00:00.000Z");
        insertList("list_other", OTHER_USER_ID, "Other", null, 1000, null);
        insertCustomField("field_second", USER_ID, "list_1", "Choice", "single_select", "[\"A\",\"B\"]", 2000);
        insertCustomField("field_first", USER_ID, "list_1", "Notes", "text", null, 1000);
        insertCustomField("field_other", OTHER_USER_ID, "list_other", "Other", "text", null, 500);

        authenticated(USER_TOKEN).when().get("/api/custom-fields").then()
                .statusCode(400).body("error", equalTo("listId is required"));
        authenticated(USER_TOKEN).when().get("/api/custom-fields?listId=").then()
                .statusCode(400).body("error", equalTo("listId is required"));
        authenticated(USER_TOKEN).when().get("/api/custom-fields?listId=list_archived").then()
                .statusCode(404).body("error", equalTo("List not found"));
        authenticated(USER_TOKEN).when().get("/api/custom-fields?listId=list_other").then()
                .statusCode(404).body("error", equalTo("List not found"));

        Response response = authenticated(USER_TOKEN).when().get("/api/custom-fields?listId=list_1");

        response.then().statusCode(200);
        assertEquals(2, response.jsonPath().getList("customFields").size());
        assertEquals("field_first", response.jsonPath().getString("customFields[0].id"));
        assertEquals("field_second", response.jsonPath().getString("customFields[1].id"));
        Map<String, Object> first = response.jsonPath().getMap("customFields[0]");
        assertEquals(Set.of(
                "id", "userId", "listId", "name", "type", "optionsJson", "sortOrder", "createdAt", "updatedAt"),
                first.keySet());
        assertEquals(USER_ID, first.get("userId"));
        assertEquals("list_1", first.get("listId"));
        assertNull(first.get("optionsJson"));
        assertEquals("[\"A\",\"B\"]", response.jsonPath().getString("customFields[1].optionsJson"));
    }

    @Test
    void createsCustomFieldsWithLegacyValidationAndOptionNormalization() throws Exception {
        insertList("list_1", USER_ID, "Active", null, 1000, null);

        authenticated(USER_TOKEN).contentType(ContentType.JSON).body("[]")
                .when().post("/api/custom-fields")
                .then().statusCode(400).body("error", equalTo("Invalid custom field payload"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"   \",\"type\":\"text\"}")
                .when().post("/api/custom-fields")
                .then().statusCode(400).body("error", equalTo("Invalid custom field payload"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"Effort\",\"type\":\"choice\"}")
                .when().post("/api/custom-fields")
                .then().statusCode(400).body("error", equalTo("Invalid custom field payload"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"Effort\",\"type\":\"text\",\"options\":null}")
                .when().post("/api/custom-fields")
                .then().statusCode(400).body("error", equalTo("Invalid custom field payload"));

        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_missing\",\"name\":\"Effort\",\"type\":\"number\",\"options\":[\"High\"]}")
                .when().post("/api/custom-fields")
                .then().statusCode(404).body("error", equalTo("List not found"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"Effort\",\"type\":\"number\",\"options\":[\"High\"]}")
                .when().post("/api/custom-fields")
                .then().statusCode(400)
                .body("error", equalTo("Only single_select custom fields can define options"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"Choice\",\"type\":\"single_select\"}")
                .when().post("/api/custom-fields")
                .then().statusCode(400)
                .body("error", equalTo("single_select custom fields require at least one option"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"Choice\",\"type\":\"single_select\",\"options\":[]}")
                .when().post("/api/custom-fields")
                .then().statusCode(400)
                .body("error", equalTo("single_select custom fields require at least one option"));

        Response textCreated = authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"Text\",\"type\":\"text\",\"options\":[]}")
                .when().post("/api/custom-fields");
        textCreated.then().statusCode(201);
        assertNull(storedCustomField(textCreated.jsonPath().getString("id")).optionsJson());

        Response selectCreated = authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_1\",\"name\":\"  Priority  \",\"type\":\"single_select\","
                        + "\"options\":[\" High \",\"High\"],\"ignored\":true}")
                .when().post("/api/custom-fields");

        selectCreated.then().statusCode(201);
        String fieldId = selectCreated.jsonPath().getString("id");
        assertTrue(fieldId.matches("field_[0-9a-f]{32}"), fieldId);
        StoredCustomField field = storedCustomField(fieldId);
        assertEquals(USER_ID, field.userId());
        assertEquals("list_1", field.listId());
        assertEquals("Priority", field.name());
        assertEquals("single_select", field.type());
        assertEquals("[\"High\",\"High\"]", field.optionsJson());
        assertTrue(field.sortOrder() > 0);
        assertTrue(field.createdAt().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z"));
        assertEquals(field.createdAt(), field.updatedAt());
    }

    @Test
    void customFieldPatchIsFullReplacementWithLegacyErrorPriorityAndTypeProtection() throws Exception {
        insertList("list_1", USER_ID, "Active", null, 1000, null);
        insertList("list_2", USER_ID, "Other", null, 2000, null);
        insertCustomField("field_text", USER_ID, "list_1", "Text", "text", null, 1000);
        insertCustomField("field_select", USER_ID, "list_1", "Choice", "single_select", "[\"A\"]", 2000);
        insertCustomField("field_values", USER_ID, "list_1", "With values", "text", null, 3000);
        insertTask("task_1", USER_ID);
        insertCustomFieldValue("value_1", USER_ID, "task_1", "field_values", "\"saved\"");

        authenticated(USER_TOKEN).contentType(ContentType.JSON).body("{}")
                .when().patch("/api/custom-fields/field_text")
                .then().statusCode(400).body("error", equalTo("Invalid custom field payload"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Missing\",\"type\":\"number\",\"options\":[\"High\"]}")
                .when().patch("/api/custom-fields/field_missing")
                .then().statusCode(404).body("error", equalTo("Custom field not found"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Effort\",\"type\":\"number\",\"options\":[\"High\"]}")
                .when().patch("/api/custom-fields/field_text")
                .then().statusCode(400)
                .body("error", equalTo("Only single_select custom fields can define options"));

        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"listId\":\"list_2\",\"name\":\"  Effort  \",\"type\":\"number\"}")
                .when().patch("/api/custom-fields/field_text")
                .then().statusCode(200).body("ok", equalTo(true));
        StoredCustomField changed = storedCustomField("field_text");
        assertEquals("list_1", changed.listId());
        assertEquals("Effort", changed.name());
        assertEquals("number", changed.type());
        assertNull(changed.optionsJson());

        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Choice renamed\",\"type\":\"single_select\"}")
                .when().patch("/api/custom-fields/field_select")
                .then().statusCode(400)
                .body("error", equalTo("single_select custom fields require at least one option"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Choice renamed\",\"type\":\"single_select\",\"options\":[\" B \",\"B\"]}")
                .when().patch("/api/custom-fields/field_select")
                .then().statusCode(200).body("ok", equalTo(true));
        assertEquals("[\"B\",\"B\"]", storedCustomField("field_select").optionsJson());

        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Blocked\",\"type\":\"number\"}")
                .when().patch("/api/custom-fields/field_values")
                .then().statusCode(409)
                .body("error", equalTo("Custom field type cannot be changed while values exist"));
        assertEquals("text", storedCustomField("field_values").type());

        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Renamed\",\"type\":\"text\"}")
                .when().patch("/api/custom-fields/field_values")
                .then().statusCode(200).body("ok", equalTo(true));
        assertEquals("Renamed", storedCustomField("field_values").name());
    }

    @Test
    void customFieldPatchAndDeleteRespectActiveOwnershipAndReferences() throws Exception {
        insertList("list_1", USER_ID, "Active", null, 1000, null);
        insertList("list_archived", USER_ID, "Archived", null, 2000, "2026-07-12T01:00:00.000Z");
        insertList("list_other", OTHER_USER_ID, "Other", null, 1000, null);
        insertCustomField("field_archived", USER_ID, "list_archived", "Archived", "text", null, 1000);
        insertCustomField("field_other", OTHER_USER_ID, "list_other", "Other", "text", null, 1000);
        insertCustomField("field_referenced", USER_ID, "list_1", "Referenced", "text", null, 1000);
        insertCustomField("field_owned", USER_ID, "list_1", "Owned", "text", null, 2000);
        insertTask("task_other", OTHER_USER_ID);
        insertCustomFieldValue("value_other", OTHER_USER_ID, "task_other", "field_referenced", "\"saved\"");

        authenticated(USER_TOKEN).when().delete("/api/custom-fields/field_referenced").then()
                .statusCode(409).body("error", equalTo("Custom field is in use"));
        assertTrue(customFieldExists("field_referenced"));

        authenticated(USER_TOKEN).when().delete("/api/custom-fields/field_owned").then()
                .statusCode(200).body("ok", equalTo(true));
        assertFalse(customFieldExists("field_owned"));

        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Blocked\",\"type\":\"text\"}")
                .when().patch("/api/custom-fields/field_archived")
                .then().statusCode(404).body("error", equalTo("Custom field not found"));
        authenticated(USER_TOKEN).when().delete("/api/custom-fields/field_archived").then()
                .statusCode(404).body("error", equalTo("Custom field not found"));
        authenticated(USER_TOKEN).contentType(ContentType.JSON)
                .body("{\"name\":\"Blocked\",\"type\":\"text\"}")
                .when().patch("/api/custom-fields/field_other")
                .then().statusCode(404).body("error", equalTo("Custom field not found"));
        authenticated(USER_TOKEN).when().delete("/api/custom-fields/field_other").then()
                .statusCode(404).body("error", equalTo("Custom field not found"));
    }

    @Test
    void customFieldDeleteMapsForeignKeyRaceToInUse() throws Exception {
        insertList("list_1", USER_ID, "Active", null, 1000, null);
        insertCustomField("field_delete_race", USER_ID, "list_1", "Race", "text", null, 1000);
        insertTask("task_field_race", USER_ID);
        createCustomFieldDeleteReferenceTrigger();

        try {
            authenticated(USER_TOKEN).when().delete("/api/custom-fields/field_delete_race").then()
                    .statusCode(409)
                    .body("error", equalTo("Custom field is in use"));
            assertTrue(customFieldExists("field_delete_race"));
        } finally {
            dropCustomFieldDeleteReferenceTrigger();
        }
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

    private void insertTag(String id, String userId, String name, String color) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into tags (id, user_id, name, color) values (?, ?, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, name);
                statement.setString(4, color);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertTask(String id, String userId) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into tasks (id, user_id, title, status, priority, sort_order, created_at, updated_at) "
                            + "values (?, ?, 'Task', 'open', 'none', 1000, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, CREATED_AT);
                statement.setString(4, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertTaskTag(String taskId, String tagId) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into task_tags (task_id, tag_id) values (?, ?)")) {
                statement.setString(1, taskId);
                statement.setString(2, tagId);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertCustomField(
            String id,
            String userId,
            String listId,
            String name,
            String type,
            String optionsJson,
            long sortOrder) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into custom_field_definitions "
                            + "(id, user_id, list_id, name, type, options_json, sort_order, created_at, updated_at) "
                            + "values (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, listId);
                statement.setString(4, name);
                statement.setString(5, type);
                statement.setString(6, optionsJson);
                statement.setLong(7, sortOrder);
                statement.setString(8, CREATED_AT);
                statement.setString(9, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void insertCustomFieldValue(String id, String userId, String taskId, String fieldId, String valueJson)
            throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "insert into custom_field_values (id, user_id, task_id, field_id, value_json, updated_at) "
                            + "values (?, ?, ?, ?, ?, ?)")) {
                statement.setString(1, id);
                statement.setString(2, userId);
                statement.setString(3, taskId);
                statement.setString(4, fieldId);
                statement.setString(5, valueJson);
                statement.setString(6, CREATED_AT);
                statement.executeUpdate();
            }
            return null;
        });
    }

    private void createCustomFieldDeleteReferenceTrigger() throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        create trigger custom_field_delete_reference_before_delete
                        before delete on custom_field_definitions
                        when old.id = 'field_delete_race'
                        begin
                            insert into custom_field_values
                                (id, user_id, task_id, field_id, value_json, updated_at)
                            values
                                ('value_delete_race', 'usr_1', 'task_field_race', old.id, '"race"',
                                 '2026-07-12T00:00:00.000Z');
                        end
                        """);
            }
            return null;
        });
    }

    private void dropCustomFieldDeleteReferenceTrigger() throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("drop trigger if exists custom_field_delete_reference_before_delete");
            }
            return null;
        });
    }

    private void createTagDeleteReferenceTrigger() throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("""
                        create trigger tag_delete_reference_before_delete
                        before delete on tags
                        when old.id = 'tag_race'
                        begin
                            insert into task_tags (task_id, tag_id) values ('task_1', old.id);
                        end
                        """);
            }
            return null;
        });
    }

    private void dropTagDeleteReferenceTrigger() throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("drop trigger if exists tag_delete_reference_before_delete");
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

    private StoredTag storedTag(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select id, user_id, name, color from tags where id = ?")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "expected tag " + id);
                    return new StoredTag(
                            rows.getString("id"),
                            rows.getString("user_id"),
                            rows.getString("name"),
                            rows.getString("color"));
                }
            }
        });
    }

    private boolean tagExists(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("select 1 from tags where id = ? limit 1")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
                }
            }
        });
    }

    private StoredCustomField storedCustomField(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select id, user_id, list_id, name, type, options_json, sort_order, created_at, updated_at "
                            + "from custom_field_definitions where id = ?")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next(), "expected custom field " + id);
                    return new StoredCustomField(
                            rows.getString("id"),
                            rows.getString("user_id"),
                            rows.getString("list_id"),
                            rows.getString("name"),
                            rows.getString("type"),
                            rows.getString("options_json"),
                            rows.getLong("sort_order"),
                            rows.getString("created_at"),
                            rows.getString("updated_at"));
                }
            }
        });
    }

    private boolean customFieldExists(String id) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select 1 from custom_field_definitions where id = ? limit 1")) {
                statement.setString(1, id);
                try (var rows = statement.executeQuery()) {
                    return rows.next();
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

    private record StoredTag(String id, String userId, String name, String color) {
    }

    private record StoredCustomField(
            String id,
            String userId,
            String listId,
            String name,
            String type,
            String optionsJson,
            long sortOrder,
            String createdAt,
            String updatedAt) {
    }
}
