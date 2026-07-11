package com.cadence.api.common;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

public final class RepeatCalculator {

    private static final Set<String> MODES = Set.of("after_completion", "by_schedule");
    private static final Set<String> FREQUENCIES = Set.of("daily", "weekly", "monthly", "yearly");

    public String computeNextDueDate(String baseDate, RepeatRule rule) {
        Objects.requireNonNull(rule, "rule");
        int interval = Math.max(1, rule.interval());
        LocalDate base = DateOnly.parse(baseDate);

        return switch (rule.frequency()) {
            case "daily" -> DateOnly.format(DateOnly.addDays(base, interval));
            case "weekly" -> DateOnly.format(nextWeeklyDate(base, rule.daysOfWeek(), interval));
            case "monthly" -> {
                LocalDate next = DateOnly.addMonths(base, interval);
                if (Boolean.TRUE.equals(rule.isMonthEnd())) {
                    yield DateOnly.format(DateOnly.toMonthEnd(next));
                }
                if (rule.dayOfMonth() != null && rule.dayOfMonth() != 0) {
                    next = next.withDayOfMonth(Math.min(rule.dayOfMonth(), next.lengthOfMonth()));
                }
                yield DateOnly.format(next);
            }
            case "yearly" -> DateOnly.format(DateOnly.addMonths(base, Math.multiplyExact(interval, 12)));
            default -> throw new IllegalStateException("Unsupported repeat frequency: " + rule.frequency());
        };
    }

    public RepeatRule validateRule(JsonNode input) {
        if (input == null || !input.isObject()) {
            throw new IllegalArgumentException("Repeat rule must be a JSON object");
        }

        String mode = requiredEnum(input, "mode", MODES);
        String frequency = requiredEnum(input, "frequency", FREQUENCIES);
        int interval = requiredInt(input, "interval", 1, 365);
        List<Integer> daysOfWeek = optionalIntArray(input, "daysOfWeek", 0, 6);
        Integer dayOfMonth = optionalInt(input, "dayOfMonth", 1, 31);
        Boolean isMonthEnd = optionalBoolean(input, "isMonthEnd");

        return new RepeatRule(mode, frequency, interval, daysOfWeek, dayOfMonth, isMonthEnd);
    }

    private static LocalDate nextWeeklyDate(LocalDate base, List<Integer> daysOfWeek, int interval) {
        int current = javascriptWeekday(base);
        List<Integer> allowed;
        if (daysOfWeek == null) {
            allowed = List.of(current);
        } else {
            allowed = new ArrayList<>(new HashSet<>(daysOfWeek));
            allowed.sort(Comparator.naturalOrder());
        }

        for (int day : allowed) {
            if (day > current) {
                return DateOnly.addDays(base, day - current);
            }
        }

        int firstDay = allowed.isEmpty() ? current : allowed.getFirst();
        return DateOnly.addDays(base, interval * 7 - current + firstDay);
    }

    private static int javascriptWeekday(LocalDate value) {
        return value.getDayOfWeek().getValue() % 7;
    }

    private static String requiredEnum(JsonNode input, String field, Set<String> allowed) {
        JsonNode value = input.get(field);
        if (value == null || !value.isTextual() || !allowed.contains(value.textValue())) {
            throw new IllegalArgumentException("Invalid repeat rule field: " + field);
        }
        return value.textValue();
    }

    private static int requiredInt(JsonNode input, String field, int minimum, int maximum) {
        JsonNode value = input.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            throw new IllegalArgumentException("Invalid repeat rule field: " + field);
        }
        int parsed = value.intValue();
        if (parsed < minimum || parsed > maximum) {
            throw new IllegalArgumentException("Invalid repeat rule field: " + field);
        }
        return parsed;
    }

    private static Integer optionalInt(JsonNode input, String field, int minimum, int maximum) {
        if (!input.has(field)) {
            return null;
        }
        return requiredInt(input, field, minimum, maximum);
    }

    private static List<Integer> optionalIntArray(JsonNode input, String field, int minimum, int maximum) {
        if (!input.has(field)) {
            return null;
        }

        JsonNode value = input.get(field);
        if (!value.isArray()) {
            throw new IllegalArgumentException("Invalid repeat rule field: " + field);
        }

        List<Integer> result = new ArrayList<>();
        for (JsonNode item : value) {
            if (!item.isIntegralNumber() || !item.canConvertToInt()) {
                throw new IllegalArgumentException("Invalid repeat rule field: " + field);
            }
            int parsed = item.intValue();
            if (parsed < minimum || parsed > maximum) {
                throw new IllegalArgumentException("Invalid repeat rule field: " + field);
            }
            result.add(parsed);
        }
        return result;
    }

    private static Boolean optionalBoolean(JsonNode input, String field) {
        if (!input.has(field)) {
            return null;
        }
        JsonNode value = input.get(field);
        if (!value.isBoolean()) {
            throw new IllegalArgumentException("Invalid repeat rule field: " + field);
        }
        return value.booleanValue();
    }

    public record RepeatRule(
            String mode,
            String frequency,
            int interval,
            List<Integer> daysOfWeek,
            Integer dayOfMonth,
            Boolean isMonthEnd) {

        public RepeatRule {
            if (mode == null || !MODES.contains(mode)) {
                throw new IllegalArgumentException("Invalid repeat rule field: mode");
            }
            if (frequency == null || !FREQUENCIES.contains(frequency)) {
                throw new IllegalArgumentException("Invalid repeat rule field: frequency");
            }
            if (daysOfWeek != null) {
                for (Integer day : daysOfWeek) {
                    if (day == null || day < 0 || day > 6) {
                        throw new IllegalArgumentException("Invalid repeat rule field: daysOfWeek");
                    }
                }
            }
            if (dayOfMonth != null && (dayOfMonth < 1 || dayOfMonth > 31)) {
                throw new IllegalArgumentException("Invalid repeat rule field: dayOfMonth");
            }
            daysOfWeek = daysOfWeek == null ? null : List.copyOf(daysOfWeek);
        }
    }
}
