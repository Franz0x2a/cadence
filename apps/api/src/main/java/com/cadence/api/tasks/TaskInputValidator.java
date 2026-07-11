package com.cadence.api.tasks;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.Set;

import com.cadence.api.common.DateOnly;
import com.fasterxml.jackson.databind.JsonNode;

public final class TaskInputValidator {

    private static final int TITLE_MAX_LENGTH = 300;
    private static final int NOTES_MAX_LENGTH = 20_000;
    private static final Set<String> PRIORITIES = Set.of("none", "low", "medium", "high");
    private static final Set<String> CUSTOM_FIELD_TYPES = Set.of(
            "text",
            "date",
            "single_select",
            "number",
            "boolean");

    public CreateTaskInput validate(JsonNode input) {
        if (input == null || !input.isObject()) {
            throw new IllegalArgumentException("Task input must be a JSON object");
        }

        String title = requiredString(input, "title").strip();
        if (title.isEmpty() || title.length() > TITLE_MAX_LENGTH) {
            throw new IllegalArgumentException("title must contain 1 to 300 characters");
        }

        String notes = optionalString(input, "notes");
        if (notes != null && notes.length() > NOTES_MAX_LENGTH) {
            throw new IllegalArgumentException("notes must not exceed 20000 characters");
        }

        String dueDate = optionalNullableString(input, "dueDate");
        if (dueDate != null && !DateOnly.isValid(dueDate)) {
            throw new IllegalArgumentException("dueDate must be a valid date-only value");
        }

        String reminderAt = optionalNullableString(input, "reminderAt");
        if (reminderAt != null) {
            validateUtcReminder(reminderAt);
        }

        String priority = input.has("priority") ? requiredString(input, "priority") : "none";
        if (!PRIORITIES.contains(priority)) {
            throw new IllegalArgumentException("priority must be none, low, medium, or high");
        }

        return new CreateTaskInput(
                optionalNullableString(input, "listId"),
                optionalNullableString(input, "sectionId"),
                title,
                notes,
                dueDate,
                reminderAt,
                priority);
    }

    public String validateCustomFieldType(JsonNode value) {
        if (value == null || !value.isTextual() || !CUSTOM_FIELD_TYPES.contains(value.textValue())) {
            throw new IllegalArgumentException("Unsupported custom field type");
        }
        return value.textValue();
    }

    private static String requiredString(JsonNode input, String field) {
        JsonNode value = input.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        return value.textValue();
    }

    private static String optionalString(JsonNode input, String field) {
        if (!input.has(field)) {
            return null;
        }
        return requiredString(input, field);
    }

    private static String optionalNullableString(JsonNode input, String field) {
        JsonNode value = input.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(field + " must be a string or null");
        }
        return value.textValue();
    }

    private static void validateUtcReminder(String value) {
        if (!value.endsWith("Z")) {
            throw new IllegalArgumentException("reminderAt must be a UTC datetime ending in Z");
        }
        try {
            Instant.parse(value);
        } catch (DateTimeException error) {
            throw new IllegalArgumentException("reminderAt must be a valid UTC datetime", error);
        }
    }
}
