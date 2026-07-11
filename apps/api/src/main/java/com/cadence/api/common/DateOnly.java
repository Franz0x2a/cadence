package com.cadence.api.common;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DateOnly {

    private static final int MIN_YEAR = 100;
    private static final int MAX_YEAR = 9999;
    private static final Pattern DATE_PATTERN = Pattern.compile("^(\\d{4})-(\\d{2})-(\\d{2})$");
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter
            .ofPattern("uuuu-MM-dd", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);

    private DateOnly() {
    }

    public static LocalDate parse(String value) {
        if (value == null) {
            throw invalid(value);
        }

        Matcher match = DATE_PATTERN.matcher(value);
        if (!match.matches()) {
            throw invalid(value);
        }

        int year = Integer.parseInt(match.group(1));
        int month = Integer.parseInt(match.group(2));
        int day = Integer.parseInt(match.group(3));
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw invalid(value);
        }

        try {
            LocalDate parsed = LocalDate.of(year, month, day);
            if (!FORMATTER.format(parsed).equals(value)) {
                throw invalid(value);
            }
            return parsed;
        } catch (DateTimeException error) {
            throw invalid(value, error);
        }
    }

    public static boolean isValid(String value) {
        try {
            parse(value);
            return true;
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    public static String format(LocalDate value) {
        requireSupportedYear(value);
        return FORMATTER.format(value);
    }

    public static LocalDate addDays(LocalDate value, int days) {
        return value.plusDays(days);
    }

    public static LocalDate addMonths(LocalDate value, int months) {
        return value.plusMonths(months);
    }

    public static LocalDate toMonthEnd(LocalDate value) {
        return value.withDayOfMonth(value.lengthOfMonth());
    }

    private static void requireSupportedYear(LocalDate value) {
        int year = value.getYear();
        if (year < MIN_YEAR || year > MAX_YEAR) {
            throw new IllegalArgumentException("Date-only year must be between 0100 and 9999");
        }
    }

    private static IllegalArgumentException invalid(String value) {
        return new IllegalArgumentException("Invalid date-only value: " + value);
    }

    private static IllegalArgumentException invalid(String value, Exception cause) {
        return new IllegalArgumentException("Invalid date-only value: " + value, cause);
    }
}
