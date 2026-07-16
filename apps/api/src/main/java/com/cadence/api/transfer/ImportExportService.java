package com.cadence.api.transfer;

import static com.cadence.api.transfer.ImportExportService.Rule.BOOLEAN;
import static com.cadence.api.transfer.ImportExportService.Rule.NON_EMPTY_STRING;
import static com.cadence.api.transfer.ImportExportService.Rule.NUMBER;
import static com.cadence.api.transfer.ImportExportService.Rule.OPTIONAL_NUMBER;
import static com.cadence.api.transfer.ImportExportService.Rule.OPTIONAL_STRING;
import static com.cadence.api.transfer.ImportExportService.Rule.STRING;

import java.sql.SQLException;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.cadence.api.error.ApiException;
import com.fasterxml.jackson.databind.JsonNode;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ImportExportService {

    public static final List<String> DATA_KEYS = List.of(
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

    private static final DateTimeFormatter ISO_MILLIS = new DateTimeFormatterBuilder()
            .appendInstant(3)
            .toFormatter();
    private static final Map<String, RowSpec> ROW_SPECS = createRowSpecs();

    private final ImportExportRepository repository;
    private final Clock clock;

    @Inject
    public ImportExportService(ImportExportRepository repository) {
        this(repository, Clock.systemUTC());
    }

    ImportExportService(ImportExportRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    public ExportPayload exportUserData(String userId) {
        String exportedAt = ISO_MILLIS.format(clock.instant().truncatedTo(ChronoUnit.MILLIS));
        return new ExportPayload(1, exportedAt, userId, repository.exportUserData(userId));
    }

    public ImportSummary importUserData(String userId, JsonNode payload) {
        Map<String, List<Map<String, Object>>> data = normalizePayload(payload, userId);
        try {
            repository.overwrite(userId, data);
        } catch (SQLException error) {
            if (isConstraintFailure(error)) {
                throw invalidPayload();
            }
            throw new IllegalStateException("Failed to import user data", error);
        }

        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String key : DATA_KEYS) {
            counts.put(key, data.get(key).size());
        }
        return new ImportSummary(counts);
    }

    private static Map<String, List<Map<String, Object>>> normalizePayload(JsonNode payload, String userId) {
        if (payload == null || !payload.isObject()) {
            throw invalidPayload();
        }
        JsonNode version = payload.get("version");
        JsonNode exportedAt = payload.get("exportedAt");
        JsonNode exportedUserId = payload.get("userId");
        JsonNode dataNode = payload.get("data");
        if (!isVersionOne(version)
                || exportedAt == null
                || !exportedAt.isTextual()
                || exportedUserId == null
                || !exportedUserId.isTextual()
                || exportedUserId.textValue().isEmpty()
                || dataNode == null
                || !dataNode.isObject()) {
            throw invalidPayload();
        }

        Map<String, List<Map<String, Object>>> normalized = new LinkedHashMap<>();
        for (String key : DATA_KEYS) {
            normalized.put(key, normalizeRows(key, dataNode.get(key), userId));
        }
        validateRelationships(normalized);
        return normalized;
    }

    private static List<Map<String, Object>> normalizeRows(String key, JsonNode rowsNode, String userId) {
        if (rowsNode == null) {
            return List.of();
        }
        if (!rowsNode.isArray()) {
            throw invalidPayload();
        }

        RowSpec spec = ROW_SPECS.get(key);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (JsonNode rowNode : rowsNode) {
            if (!rowNode.isObject()) {
                throw invalidPayload();
            }
            Map<String, Object> row = pickColumns(rowNode, spec.columns());
            if (spec.validateBeforeUserRewrite()) {
                validateRow(row, spec.rules());
            }
            if (spec.rewriteUserId()) {
                row.put("userId", userId);
            }
            if (!spec.validateBeforeUserRewrite()) {
                validateRow(row, spec.rules());
            }
            rows.add(row);
        }
        return List.copyOf(rows);
    }

    private static Map<String, Object> pickColumns(JsonNode rowNode, List<String> columns) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (String column : columns) {
            if (rowNode.has(column)) {
                row.put(column, scalarValue(rowNode.get(column)));
            }
        }
        return row;
    }

    private static Object scalarValue(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isTextual()) {
            return value.textValue();
        }
        if (value.isBoolean()) {
            return value.booleanValue();
        }
        if (value.isNumber()) {
            double number = value.doubleValue();
            if (Double.isFinite(number)
                    && number == Math.rint(number)
                    && number >= Long.MIN_VALUE
                    && number <= Long.MAX_VALUE) {
                return (long) number;
            }
            return number;
        }
        return value;
    }

    private static void validateRow(Map<String, Object> row, Map<String, Rule> rules) {
        for (Map.Entry<String, Rule> entry : rules.entrySet()) {
            String field = entry.getKey();
            if (!entry.getValue().accepts(row.containsKey(field), row.get(field))) {
                throw invalidPayload();
            }
        }
    }

    private static void validateRelationships(Map<String, List<Map<String, Object>>> data) {
        Set<String> listIds = idSet(data.get("lists"));
        Set<String> sectionIds = idSet(data.get("sections"));
        Set<String> repeatRuleIds = idSet(data.get("repeatRules"));
        Set<String> taskIds = idSet(data.get("tasks"));
        Set<String> tagIds = idSet(data.get("tags"));
        Set<String> fieldIds = idSet(data.get("customFieldDefinitions"));
        Map<String, Map<String, Object>> sectionsById = rowMap(data.get("sections"));
        Map<String, Map<String, Object>> tasksById = rowMap(data.get("tasks"));
        Map<String, Map<String, Object>> fieldsById = rowMap(data.get("customFieldDefinitions"));

        for (Map<String, Object> section : data.get("sections")) {
            requireIn(section.get("listId"), listIds);
        }
        for (Map<String, Object> field : data.get("customFieldDefinitions")) {
            requireIn(field.get("listId"), listIds);
        }
        for (Map<String, Object> task : data.get("tasks")) {
            requireOptionalIn(task.get("listId"), listIds);
            requireOptionalIn(task.get("sectionId"), sectionIds);
            requireOptionalIn(task.get("repeatRuleId"), repeatRuleIds);
            if (isNonEmptyString(task.get("sectionId"))) {
                if (!isNonEmptyString(task.get("listId"))) {
                    throw invalidPayload();
                }
                Map<String, Object> section = sectionsById.get(task.get("sectionId"));
                if (section == null || !Objects.equals(section.get("listId"), task.get("listId"))) {
                    throw invalidPayload();
                }
            }
        }
        for (Map<String, Object> item : data.get("checklistItems")) {
            requireIn(item.get("taskId"), taskIds);
        }
        for (Map<String, Object> taskTag : data.get("taskTags")) {
            requireIn(taskTag.get("taskId"), taskIds);
            requireIn(taskTag.get("tagId"), tagIds);
        }
        for (Map<String, Object> value : data.get("customFieldValues")) {
            requireIn(value.get("taskId"), taskIds);
            requireIn(value.get("fieldId"), fieldIds);
            Map<String, Object> task = tasksById.get(value.get("taskId"));
            Map<String, Object> field = fieldsById.get(value.get("fieldId"));
            if (task == null
                    || field == null
                    || !isNonEmptyString(task.get("listId"))
                    || !Objects.equals(field.get("listId"), task.get("listId"))) {
                throw invalidPayload();
            }
        }
        for (Map<String, Object> delivery : data.get("reminderDeliveries")) {
            requireIn(delivery.get("taskId"), taskIds);
        }
    }

    private static Set<String> idSet(List<Map<String, Object>> rows) {
        Set<String> ids = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            Object id = row.get("id");
            if (id instanceof String value && !value.isEmpty()) {
                ids.add(value);
            }
        }
        return ids;
    }

    private static Map<String, Map<String, Object>> rowMap(List<Map<String, Object>> rows) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            if (row.get("id") instanceof String id && !id.isEmpty()) {
                result.put(id, row);
            }
        }
        return result;
    }

    private static void requireIn(Object value, Set<String> ids) {
        if (!(value instanceof String stringValue) || stringValue.isEmpty() || !ids.contains(stringValue)) {
            throw invalidPayload();
        }
    }

    private static void requireOptionalIn(Object value, Set<String> ids) {
        if (value != null && (!(value instanceof String stringValue) || !ids.contains(stringValue))) {
            throw invalidPayload();
        }
    }

    private static boolean isNonEmptyString(Object value) {
        return value instanceof String stringValue && !stringValue.isEmpty();
    }

    private static boolean isVersionOne(JsonNode value) {
        return value != null
                && value.isNumber()
                && Double.isFinite(value.doubleValue())
                && value.doubleValue() == 1.0d;
    }

    private static boolean isConstraintFailure(SQLException error) {
        SQLException current = error;
        while (current != null) {
            String message = current.getMessage();
            if (current.getErrorCode() == 19
                    || (message != null && message.toUpperCase(Locale.ROOT).contains("CONSTRAINT"))
                    || (message != null && message.toUpperCase(Locale.ROOT).contains("FOREIGN KEY"))
                    || (message != null && message.toUpperCase(Locale.ROOT).contains("UNIQUE"))) {
                return true;
            }
            current = current.getNextException();
        }
        return false;
    }

    private static ApiException invalidPayload() {
        return new ApiException(400, "Invalid import payload");
    }

    private static Map<String, RowSpec> createRowSpecs() {
        Map<String, RowSpec> specs = new LinkedHashMap<>();
        specs.put("lists", spec(true, false,
                List.of("id", "userId", "name", "color", "sortOrder", "archivedAt", "createdAt", "updatedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "name", STRING,
                        "color", OPTIONAL_STRING,
                        "sortOrder", NUMBER,
                        "archivedAt", OPTIONAL_STRING,
                        "createdAt", STRING,
                        "updatedAt", STRING)));
        specs.put("sections", spec(true, false,
                List.of("id", "userId", "listId", "name", "sortOrder", "createdAt", "updatedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "listId", NON_EMPTY_STRING,
                        "name", STRING,
                        "sortOrder", NUMBER,
                        "createdAt", STRING,
                        "updatedAt", STRING)));
        specs.put("repeatRules", spec(true, false,
                List.of("id", "userId", "mode", "frequency", "interval", "daysOfWeekJson", "dayOfMonth",
                        "isMonthEnd", "createdAt", "updatedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "mode", STRING,
                        "frequency", STRING,
                        "interval", NUMBER,
                        "daysOfWeekJson", OPTIONAL_STRING,
                        "dayOfMonth", OPTIONAL_NUMBER,
                        "isMonthEnd", BOOLEAN,
                        "createdAt", STRING,
                        "updatedAt", STRING)));
        specs.put("tasks", spec(true, false,
                List.of("id", "userId", "listId", "sectionId", "title", "notes", "status", "priority",
                        "dueDate", "startAt", "reminderAt", "completedAt", "sortOrder", "repeatRuleId",
                        "createdAt", "updatedAt", "deletedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "listId", OPTIONAL_STRING,
                        "sectionId", OPTIONAL_STRING,
                        "title", STRING,
                        "notes", OPTIONAL_STRING,
                        "status", STRING,
                        "priority", STRING,
                        "dueDate", OPTIONAL_STRING,
                        "startAt", OPTIONAL_STRING,
                        "reminderAt", OPTIONAL_STRING,
                        "completedAt", OPTIONAL_STRING,
                        "sortOrder", NUMBER,
                        "repeatRuleId", OPTIONAL_STRING,
                        "createdAt", STRING,
                        "updatedAt", STRING,
                        "deletedAt", OPTIONAL_STRING)));
        specs.put("checklistItems", spec(true, false,
                List.of("id", "userId", "taskId", "title", "checked", "sortOrder", "createdAt", "updatedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "taskId", NON_EMPTY_STRING,
                        "title", STRING,
                        "checked", BOOLEAN,
                        "sortOrder", NUMBER,
                        "createdAt", STRING,
                        "updatedAt", STRING)));
        specs.put("tags", spec(true, false,
                List.of("id", "userId", "name", "color"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "name", STRING,
                        "color", OPTIONAL_STRING)));
        specs.put("taskTags", spec(false, false,
                List.of("taskId", "tagId"),
                rules(
                        "taskId", NON_EMPTY_STRING,
                        "tagId", NON_EMPTY_STRING)));
        specs.put("customFieldDefinitions", spec(true, false,
                List.of("id", "userId", "listId", "name", "type", "optionsJson", "sortOrder", "createdAt",
                        "updatedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "listId", NON_EMPTY_STRING,
                        "name", STRING,
                        "type", STRING,
                        "optionsJson", OPTIONAL_STRING,
                        "sortOrder", NUMBER,
                        "createdAt", STRING,
                        "updatedAt", STRING)));
        specs.put("customFieldValues", spec(true, true,
                List.of("id", "userId", "taskId", "fieldId", "valueJson", "updatedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "taskId", NON_EMPTY_STRING,
                        "fieldId", NON_EMPTY_STRING,
                        "valueJson", STRING,
                        "updatedAt", STRING)));
        specs.put("reminderDeliveries", spec(true, true,
                List.of("id", "userId", "taskId", "reminderAt", "channel", "status", "attemptCount",
                        "lastError", "sentAt", "createdAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "taskId", NON_EMPTY_STRING,
                        "reminderAt", STRING,
                        "channel", STRING,
                        "status", STRING,
                        "attemptCount", NUMBER,
                        "lastError", OPTIONAL_STRING,
                        "sentAt", OPTIONAL_STRING,
                        "createdAt", STRING)));
        specs.put("dailyCadences", spec(true, false,
                List.of("id", "userId", "date", "focusText", "energyLevel", "mood", "reviewText", "createdAt",
                        "updatedAt"),
                rules(
                        "id", NON_EMPTY_STRING,
                        "userId", NON_EMPTY_STRING,
                        "date", STRING,
                        "focusText", OPTIONAL_STRING,
                        "energyLevel", OPTIONAL_NUMBER,
                        "mood", OPTIONAL_STRING,
                        "reviewText", OPTIONAL_STRING,
                        "createdAt", STRING,
                        "updatedAt", STRING)));
        return Map.copyOf(specs);
    }

    private static RowSpec spec(
            boolean rewriteUserId,
            boolean validateBeforeUserRewrite,
            List<String> columns,
            Map<String, Rule> rules) {
        return new RowSpec(columns, rules, rewriteUserId, validateBeforeUserRewrite);
    }

    private static Map<String, Rule> rules(Object... entries) {
        Map<String, Rule> rules = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            rules.put((String) entries[index], (Rule) entries[index + 1]);
        }
        return Map.copyOf(rules);
    }

    enum Rule {
        STRING,
        NON_EMPTY_STRING,
        OPTIONAL_STRING,
        NUMBER,
        OPTIONAL_NUMBER,
        BOOLEAN;

        boolean accepts(boolean present, Object value) {
            return switch (this) {
                case STRING -> present && value instanceof String;
                case NON_EMPTY_STRING -> present && value instanceof String stringValue && !stringValue.isEmpty();
                case OPTIONAL_STRING -> !present || value == null || value instanceof String;
                case NUMBER -> present && finiteNumber(value);
                case OPTIONAL_NUMBER -> !present || value == null || finiteNumber(value);
                case BOOLEAN -> present && value instanceof Boolean;
            };
        }

        private static boolean finiteNumber(Object value) {
            return value instanceof Number number && Double.isFinite(number.doubleValue());
        }
    }

    private record RowSpec(
            List<String> columns,
            Map<String, Rule> rules,
            boolean rewriteUserId,
            boolean validateBeforeUserRewrite) {
    }

    public record ExportPayload(
            int version,
            String exportedAt,
            String userId,
            Map<String, List<Map<String, Object>>> data) {
    }

    public record ImportSummary(Map<String, Integer> counts) {
    }
}
