package com.cadence.api.metadata;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.cadence.api.common.EcmaScriptStrings;
import com.cadence.api.error.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;

final class MetadataSupport {

    private static final DateTimeFormatter ISO_MILLIS = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();

    private MetadataSupport() {
    }

    static ObjectReader strictReader(ObjectMapper objectMapper) {
        return objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    static JsonNode objectPayload(ObjectReader reader, String body, String errorMessage) {
        try {
            JsonNode payload = reader.readTree(body);
            if (payload == null || !payload.isObject()) {
                throw invalid(errorMessage);
            }
            return payload;
        } catch (JsonProcessingException | IllegalArgumentException error) {
            throw invalid(errorMessage);
        }
    }

    static String trimmedText(JsonNode payload, String field, int maxLength, String errorMessage) {
        JsonNode value = payload.get(field);
        if (value == null || !value.isTextual()) {
            throw invalid(errorMessage);
        }
        String normalized = EcmaScriptStrings.trim(value.textValue());
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw invalid(errorMessage);
        }
        return normalized;
    }

    static String text(JsonNode payload, String field, String errorMessage) {
        JsonNode value = payload.get(field);
        if (value == null || !value.isTextual() || value.textValue().isEmpty()) {
            throw invalid(errorMessage);
        }
        return value.textValue();
    }

    static NullableText nullableText(JsonNode payload, String field, int maxLength, String errorMessage) {
        if (!payload.has(field)) {
            return new NullableText(false, null);
        }
        JsonNode value = payload.get(field);
        if (value == null || value.isNull()) {
            return new NullableText(true, null);
        }
        if (!value.isTextual() || value.textValue().length() > maxLength) {
            throw invalid(errorMessage);
        }
        return new NullableText(true, value.textValue());
    }

    static List<String> ids(JsonNode payload, String errorMessage) {
        JsonNode value = payload.get("ids");
        if (value == null || !value.isArray() || value.isEmpty()) {
            throw invalid(errorMessage);
        }
        List<String> ids = new ArrayList<>(value.size());
        for (JsonNode item : value) {
            if (!item.isTextual() || item.textValue().isEmpty()) {
                throw invalid(errorMessage);
            }
            ids.add(item.textValue());
        }
        return List.copyOf(ids);
    }

    static boolean hasDuplicates(List<String> ids) {
        return ids.size() != new HashSet<>(ids).size();
    }

    static String now(Clock clock) {
        Instant value = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return ISO_MILLIS.format(value);
    }

    static ApiException invalid(String message) {
        return new ApiException(400, message);
    }

    record NullableText(boolean present, String value) {
    }
}
