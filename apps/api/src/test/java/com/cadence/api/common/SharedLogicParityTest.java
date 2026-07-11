package com.cadence.api.common;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.cadence.api.common.RepeatCalculator.RepeatRule;
import com.cadence.api.tasks.CreateTaskInput;
import com.cadence.api.tasks.TaskInputValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;

class SharedLogicParityTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final JsonNode FIXTURE = loadFixture();

    @Test
    void createsPrefixedLowercaseUuidIdentifiers() {
        JsonNode idCase = FIXTURE.get("id");
        UUID fixedUuid = UUID.fromString(idCase.get("uuid").textValue());
        IdGenerator generator = new IdGenerator(() -> fixedUuid);

        String generated = generator.create(idCase.get("prefix").textValue());

        assertEquals(idCase.get("expected").textValue(), generated);
        assertTrue(Pattern.matches(idCase.get("pattern").textValue(), generated));
        assertTrue(Pattern.matches(
                idCase.get("pattern").textValue(),
                new IdGenerator().create(idCase.get("prefix").textValue())));
    }

    @Test
    void validatesAndFormatsDateOnlyValues() {
        for (JsonNode dateCase : FIXTURE.get("dateOnly")) {
            String value = dateCase.get("value").textValue();
            boolean valid = dateCase.get("valid").booleanValue();

            assertEquals(valid, DateOnly.isValid(value), value);
            if (valid) {
                assertEquals(value, DateOnly.format(DateOnly.parse(value)));
            }
        }
    }

    @Test
    void appliesUtcStyleDateArithmetic() {
        for (JsonNode dateCase : FIXTURE.get("dateArithmetic")) {
            String name = dateCase.get("operation").textValue() + " " + dateCase.get("baseDate").textValue();
            if (!dateCase.get("valid").booleanValue()) {
                assertTrue(dateCase.path("expectError").booleanValue(), name);
                assertThrows(IllegalArgumentException.class, () -> formatDateArithmetic(dateCase), name);
                continue;
            }

            assertEquals(dateCase.get("expected").textValue(), formatDateArithmetic(dateCase), name);
        }
    }

    private static String formatDateArithmetic(JsonNode dateCase) {
        LocalDate base = DateOnly.parse(dateCase.get("baseDate").textValue());
        LocalDate result = switch (dateCase.get("operation").textValue()) {
            case "addDays" -> DateOnly.addDays(base, dateCase.get("amount").intValue());
            case "addMonths" -> DateOnly.addMonths(base, dateCase.get("amount").intValue());
            case "toMonthEnd" -> DateOnly.toMonthEnd(base);
            default -> throw new AssertionError("Unsupported fixture date operation");
        };
        return DateOnly.format(result);
    }

    @Test
    void computesRepeatDatesFromSharedFixture() {
        RepeatCalculator calculator = new RepeatCalculator();

        for (JsonNode repeatCase : FIXTURE.get("repeat")) {
            String actual = calculator.computeNextDueDate(
                    repeatCase.get("baseDate").textValue(),
                    directRule(repeatCase.get("rule")));

            assertEquals(repeatCase.get("expected").textValue(), actual, repeatCase.get("name").textValue());
        }
    }

    @Test
    void validatesRepeatRulesAtTheSchemaBoundary() {
        RepeatCalculator calculator = new RepeatCalculator();

        for (JsonNode validationCase : FIXTURE.get("repeatValidation")) {
            JsonNode rule = validationCase.get("rule");
            String name = validationCase.get("name").textValue();
            if (validationCase.get("valid").booleanValue()) {
                assertDoesNotThrow(() -> calculator.validateRule(rule), name);
            } else {
                assertThrows(IllegalArgumentException.class, () -> calculator.validateRule(rule), name);
            }
        }
    }

    @Test
    void validatesAndNormalizesTaskInputFromSharedFixture() {
        TaskInputValidator validator = new TaskInputValidator();
        List<Executable> validations = new ArrayList<>();

        for (JsonNode validationCase : FIXTURE.get("taskValidation")) {
            validations.add(() -> assertTaskValidationCase(validator, validationCase));
        }

        assertAll(validations);
    }

    private static void assertTaskValidationCase(TaskInputValidator validator, JsonNode validationCase) {
        JsonNode input = validationCase.get("input");
        String name = validationCase.get("name").textValue();
        if (!validationCase.get("valid").booleanValue()) {
            assertThrows(IllegalArgumentException.class, () -> validator.validate(input), name);
            return;
        }

        CreateTaskInput normalized = validator.validate(input);
        JsonNode normalizedJson = OBJECT_MAPPER.valueToTree(normalized);
        assertEquals(validationCase.get("expected"), normalizedJson, name);

        JsonNode unknownField = validationCase.get("unknownField");
        if (unknownField != null) {
            assertFalse(normalizedJson.has(unknownField.textValue()), name);
        }
    }

    @Test
    void preservesTaskTitleAndNotesLengthLimits() {
        TaskInputValidator validator = new TaskInputValidator();
        int titleMax = FIXTURE.path("taskLimits").path("titleMax").intValue();
        int notesMax = FIXTURE.path("taskLimits").path("notesMax").intValue();

        ObjectNode valid = OBJECT_MAPPER.createObjectNode()
                .put("title", "t".repeat(titleMax))
                .put("notes", "n".repeat(notesMax));
        assertDoesNotThrow(() -> validator.validate(valid));

        ObjectNode longTitle = OBJECT_MAPPER.createObjectNode().put("title", "t".repeat(titleMax + 1));
        assertThrows(IllegalArgumentException.class, () -> validator.validate(longTitle));

        ObjectNode longNotes = OBJECT_MAPPER.createObjectNode()
                .put("title", "Notes")
                .put("notes", "n".repeat(notesMax + 1));
        assertThrows(IllegalArgumentException.class, () -> validator.validate(longNotes));
    }

    @Test
    void acceptsExactlyTheSharedCustomFieldTypes() {
        TaskInputValidator validator = new TaskInputValidator();

        for (JsonNode type : FIXTURE.path("customFieldTypes").path("valid")) {
            assertEquals(type.textValue(), validator.validateCustomFieldType(TextNode.valueOf(type.textValue())));
        }
        for (JsonNode type : FIXTURE.path("customFieldTypes").path("invalid")) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> validator.validateCustomFieldType(TextNode.valueOf(type.textValue())),
                    type.textValue());
        }
    }

    private static RepeatRule directRule(JsonNode rule) {
        List<Integer> daysOfWeek = null;
        if (rule.has("daysOfWeek")) {
            daysOfWeek = new ArrayList<>();
            for (JsonNode day : rule.get("daysOfWeek")) {
                daysOfWeek.add(day.intValue());
            }
        }
        return new RepeatRule(
                rule.get("mode").textValue(),
                rule.get("frequency").textValue(),
                rule.get("interval").intValue(),
                daysOfWeek,
                nullableInt(rule, "dayOfMonth"),
                nullableBoolean(rule, "isMonthEnd"));
    }

    private static Integer nullableInt(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.intValue();
    }

    private static Boolean nullableBoolean(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.booleanValue();
    }

    private static JsonNode loadFixture() {
        try (InputStream input = Thread.currentThread().getContextClassLoader()
                .getResourceAsStream("parity/shared-logic-cases.json")) {
            assertNotNull(input, "shared parity fixture must be on the test classpath");
            return OBJECT_MAPPER.readTree(input);
        } catch (IOException error) {
            throw new IllegalStateException("Unable to load shared parity fixture", error);
        }
    }
}
