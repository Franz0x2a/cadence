package com.cadence.api.tasks;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.cadence.api.common.DateOnly;
import com.fasterxml.jackson.databind.JsonNode;

public final class TaskInputValidator {

    private static final int TITLE_MAX_LENGTH = 300;
    private static final int NOTES_MAX_LENGTH = 20_000;
    private static final Pattern UTC_DATETIME_PATTERN = Pattern.compile(
            "^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})(?::(\\d{2})(?:\\.(\\d+))?)?Z$");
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

        String title = trimEcmaScriptWhitespace(requiredString(input, "title"));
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
        Matcher match = UTC_DATETIME_PATTERN.matcher(value);
        if (!match.matches()) {
            throw new IllegalArgumentException("reminderAt must be a valid UTC datetime ending in Z");
        }

        try {
            LocalDate.of(
                    Integer.parseInt(match.group(1)),
                    Integer.parseInt(match.group(2)),
                    Integer.parseInt(match.group(3)));
            LocalTime.of(
                    Integer.parseInt(match.group(4)),
                    Integer.parseInt(match.group(5)),
                    match.group(6) == null ? 0 : Integer.parseInt(match.group(6)));
        } catch (DateTimeException error) {
            throw new IllegalArgumentException("reminderAt must be a valid UTC datetime", error);
        }
    }

    private static String trimEcmaScriptWhitespace(String value) {
        int start = 0;
        int end = value.length();

        while (start < end) {
            int codePoint = value.codePointAt(start);
            if (!isEcmaScriptWhitespace(codePoint)) {
                break;
            }
            start += Character.charCount(codePoint);
        }

        while (start < end) {
            int codePoint = value.codePointBefore(end);
            if (!isEcmaScriptWhitespace(codePoint)) {
                break;
            }
            end -= Character.charCount(codePoint);
        }

        return value.substring(start, end);
    }

    private static boolean isEcmaScriptWhitespace(int codePoint) {
        return codePoint >= 0x0009 && codePoint <= 0x000D
                || codePoint == 0x0020
                || codePoint == 0x00A0
                || codePoint == 0x1680
                || codePoint >= 0x2000 && codePoint <= 0x200A
                || codePoint == 0x2028
                || codePoint == 0x2029
                || codePoint == 0x202F
                || codePoint == 0x205F
                || codePoint == 0x3000
                || codePoint == 0xFEFF;
    }
}
