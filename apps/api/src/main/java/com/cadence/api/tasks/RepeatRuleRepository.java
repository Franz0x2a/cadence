package com.cadence.api.tasks;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class RepeatRuleRepository {

    public Optional<RepeatRuleRow> findOwned(
            Connection connection,
            String userId,
            String repeatRuleId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                select id, mode, frequency, interval, days_of_week_json, day_of_month, is_month_end
                from repeat_rules
                where id = ? and user_id = ?
                limit 1
                """)) {
            statement.setString(1, repeatRuleId);
            statement.setString(2, userId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) {
                    return Optional.empty();
                }
                Integer dayOfMonth = rows.getObject("day_of_month") == null
                        ? null
                        : rows.getInt("day_of_month");
                return Optional.of(new RepeatRuleRow(
                        rows.getString("id"),
                        rows.getString("mode"),
                        rows.getString("frequency"),
                        rows.getInt("interval"),
                        rows.getString("days_of_week_json"),
                        dayOfMonth,
                        rows.getBoolean("is_month_end")));
            }
        }
    }

    public record RepeatRuleRow(
            String id,
            String mode,
            String frequency,
            int interval,
            String daysOfWeekJson,
            Integer dayOfMonth,
            boolean isMonthEnd) {
    }
}
