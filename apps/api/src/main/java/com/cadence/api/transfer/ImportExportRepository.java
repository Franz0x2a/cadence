package com.cadence.api.transfer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ImportExportRepository {

    private final Database database;

    @Inject
    public ImportExportRepository(Database database) {
        this.database = database;
    }

    public Map<String, List<Map<String, Object>>> exportUserData(String userId) {
        try {
            return database.transaction(connection -> {
                Map<String, List<Map<String, Object>>> data = new LinkedHashMap<>();
                data.put("lists", query(connection, """
                        select id, user_id, name, color, sort_order, archived_at, created_at, updated_at
                        from lists where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "name", rows.getString("name"),
                                "color", rows.getString("color"),
                                "sortOrder", rows.getObject("sort_order"),
                                "archivedAt", rows.getString("archived_at"),
                                "createdAt", rows.getString("created_at"),
                                "updatedAt", rows.getString("updated_at"))));
                data.put("sections", query(connection, """
                        select id, user_id, list_id, name, sort_order, created_at, updated_at
                        from sections where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "listId", rows.getString("list_id"),
                                "name", rows.getString("name"),
                                "sortOrder", rows.getObject("sort_order"),
                                "createdAt", rows.getString("created_at"),
                                "updatedAt", rows.getString("updated_at"))));
                data.put("repeatRules", query(connection, """
                        select id, user_id, mode, frequency, interval, days_of_week_json, day_of_month,
                               is_month_end, created_at, updated_at
                        from repeat_rules where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "mode", rows.getString("mode"),
                                "frequency", rows.getString("frequency"),
                                "interval", rows.getObject("interval"),
                                "daysOfWeekJson", rows.getString("days_of_week_json"),
                                "dayOfMonth", rows.getObject("day_of_month"),
                                "isMonthEnd", rows.getInt("is_month_end") != 0,
                                "createdAt", rows.getString("created_at"),
                                "updatedAt", rows.getString("updated_at"))));
                data.put("tasks", query(connection, """
                        select id, user_id, list_id, section_id, title, notes, status, priority, due_date,
                               start_at, reminder_at, completed_at, sort_order, repeat_rule_id,
                               created_at, updated_at, deleted_at
                        from tasks where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "listId", rows.getString("list_id"),
                                "sectionId", rows.getString("section_id"),
                                "title", rows.getString("title"),
                                "notes", rows.getString("notes"),
                                "status", rows.getString("status"),
                                "priority", rows.getString("priority"),
                                "dueDate", rows.getString("due_date"),
                                "startAt", rows.getString("start_at"),
                                "reminderAt", rows.getString("reminder_at"),
                                "completedAt", rows.getString("completed_at"),
                                "sortOrder", rows.getObject("sort_order"),
                                "repeatRuleId", rows.getString("repeat_rule_id"),
                                "createdAt", rows.getString("created_at"),
                                "updatedAt", rows.getString("updated_at"),
                                "deletedAt", rows.getString("deleted_at"))));
                data.put("checklistItems", query(connection, """
                        select id, user_id, task_id, title, checked, sort_order, created_at, updated_at
                        from checklist_items where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "taskId", rows.getString("task_id"),
                                "title", rows.getString("title"),
                                "checked", rows.getInt("checked") != 0,
                                "sortOrder", rows.getObject("sort_order"),
                                "createdAt", rows.getString("created_at"),
                                "updatedAt", rows.getString("updated_at"))));
                data.put("tags", query(connection, """
                        select id, user_id, name, color
                        from tags where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "name", rows.getString("name"),
                                "color", rows.getString("color"))));
                data.put("taskTags", query(connection, """
                        select tt.task_id, tt.tag_id
                        from task_tags tt
                        join tasks t on t.id = tt.task_id
                        join tags g on g.id = tt.tag_id
                        where t.user_id = ? and g.user_id = ?
                        """, List.of(userId, userId), rows -> row(
                                "taskId", rows.getString("task_id"),
                                "tagId", rows.getString("tag_id"))));
                data.put("customFieldDefinitions", query(connection, """
                        select id, user_id, list_id, name, type, options_json, sort_order, created_at, updated_at
                        from custom_field_definitions where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "listId", rows.getString("list_id"),
                                "name", rows.getString("name"),
                                "type", rows.getString("type"),
                                "optionsJson", rows.getString("options_json"),
                                "sortOrder", rows.getObject("sort_order"),
                                "createdAt", rows.getString("created_at"),
                                "updatedAt", rows.getString("updated_at"))));
                data.put("customFieldValues", query(connection, """
                        select id, user_id, task_id, field_id, value_json, updated_at
                        from custom_field_values where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "taskId", rows.getString("task_id"),
                                "fieldId", rows.getString("field_id"),
                                "valueJson", rows.getString("value_json"),
                                "updatedAt", rows.getString("updated_at"))));
                data.put("reminderDeliveries", query(connection, """
                        select id, user_id, task_id, reminder_at, channel, status, attempt_count,
                               last_error, sent_at, created_at
                        from reminder_deliveries where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "taskId", rows.getString("task_id"),
                                "reminderAt", rows.getString("reminder_at"),
                                "channel", rows.getString("channel"),
                                "status", rows.getString("status"),
                                "attemptCount", rows.getObject("attempt_count"),
                                "lastError", rows.getString("last_error"),
                                "sentAt", rows.getString("sent_at"),
                                "createdAt", rows.getString("created_at"))));
                data.put("dailyCadences", query(connection, """
                        select id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
                        from daily_cadences where user_id = ?
                        """, List.of(userId), rows -> row(
                                "id", rows.getString("id"),
                                "userId", rows.getString("user_id"),
                                "date", rows.getString("date"),
                                "focusText", rows.getString("focus_text"),
                                "energyLevel", rows.getObject("energy_level"),
                                "mood", rows.getString("mood"),
                                "reviewText", rows.getString("review_text"),
                                "createdAt", rows.getString("created_at"),
                                "updatedAt", rows.getString("updated_at"))));
                return Collections.unmodifiableMap(data);
            });
        } catch (SQLException error) {
            throw new IllegalStateException("Failed to export user data", error);
        }
    }

    public void overwrite(String userId, Map<String, List<Map<String, Object>>> data) throws SQLException {
        database.transaction(connection -> {
            deleteCurrentUserRows(connection, userId);
            insertRows(connection, data);
            return null;
        });
    }

    private static void deleteCurrentUserRows(Connection connection, String userId) throws SQLException {
        executeDelete(connection,
                "delete from task_tags where task_id in (select id from tasks where user_id = ?)", userId);
        executeDelete(connection,
                "delete from task_tags where tag_id in (select id from tags where user_id = ?)", userId);
        executeDelete(connection, "delete from custom_field_values where user_id = ?", userId);
        executeDelete(connection, "delete from reminder_deliveries where user_id = ?", userId);
        executeDelete(connection, "delete from checklist_items where user_id = ?", userId);
        executeDelete(connection, "delete from tasks where user_id = ?", userId);
        executeDelete(connection, "delete from custom_field_definitions where user_id = ?", userId);
        executeDelete(connection, "delete from sections where user_id = ?", userId);
        executeDelete(connection, "delete from repeat_rules where user_id = ?", userId);
        executeDelete(connection, "delete from tags where user_id = ?", userId);
        executeDelete(connection, "delete from daily_cadences where user_id = ?", userId);
        executeDelete(connection, "delete from lists where user_id = ?", userId);
    }

    private static void insertRows(Connection connection, Map<String, List<Map<String, Object>>> data)
            throws SQLException {
        insert(connection, data.get("lists"), """
                insert into lists (id, user_id, name, color, sort_order, archived_at, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "name", "color", "sortOrder", "archivedAt", "createdAt", "updatedAt");
        insert(connection, data.get("sections"), """
                insert into sections (id, user_id, list_id, name, sort_order, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "listId", "name", "sortOrder", "createdAt", "updatedAt");
        insert(connection, data.get("repeatRules"), """
                insert into repeat_rules (
                    id, user_id, mode, frequency, interval, days_of_week_json, day_of_month,
                    is_month_end, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "mode", "frequency", "interval", "daysOfWeekJson", "dayOfMonth",
                "isMonthEnd", "createdAt", "updatedAt");
        insert(connection, data.get("customFieldDefinitions"), """
                insert into custom_field_definitions (
                    id, user_id, list_id, name, type, options_json, sort_order, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "listId", "name", "type", "optionsJson", "sortOrder", "createdAt",
                "updatedAt");
        insert(connection, data.get("tasks"), """
                insert into tasks (
                    id, user_id, list_id, section_id, title, notes, status, priority, due_date,
                    start_at, reminder_at, completed_at, sort_order, repeat_rule_id,
                    created_at, updated_at, deleted_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "listId", "sectionId", "title", "notes", "status", "priority",
                "dueDate", "startAt", "reminderAt", "completedAt", "sortOrder", "repeatRuleId",
                "createdAt", "updatedAt", "deletedAt");
        insert(connection, data.get("checklistItems"), """
                insert into checklist_items (id, user_id, task_id, title, checked, sort_order, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "taskId", "title", "checked", "sortOrder", "createdAt", "updatedAt");
        insert(connection, data.get("tags"), """
                insert into tags (id, user_id, name, color) values (?, ?, ?, ?)
                """, "id", "userId", "name", "color");
        insert(connection, data.get("taskTags"), """
                insert into task_tags (task_id, tag_id) values (?, ?)
                """, "taskId", "tagId");
        insert(connection, data.get("customFieldValues"), """
                insert into custom_field_values (id, user_id, task_id, field_id, value_json, updated_at)
                values (?, ?, ?, ?, ?, ?)
                """, "id", "userId", "taskId", "fieldId", "valueJson", "updatedAt");
        insert(connection, data.get("reminderDeliveries"), """
                insert into reminder_deliveries (
                    id, user_id, task_id, reminder_at, channel, status, attempt_count,
                    last_error, sent_at, created_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "taskId", "reminderAt", "channel", "status", "attemptCount",
                "lastError", "sentAt", "createdAt");
        insert(connection, data.get("dailyCadences"), """
                insert into daily_cadences (
                    id, user_id, date, focus_text, energy_level, mood, review_text, created_at, updated_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, "id", "userId", "date", "focusText", "energyLevel", "mood", "reviewText",
                "createdAt", "updatedAt");
    }

    private static void insert(
            Connection connection,
            List<Map<String, Object>> rows,
            String sql,
            String... fields) throws SQLException {
        if (rows == null || rows.isEmpty()) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (Map<String, Object> row : rows) {
                for (int index = 0; index < fields.length; index++) {
                    bind(statement, index + 1, row.get(fields[index]));
                }
                statement.executeUpdate();
            }
        }
    }

    private static void bind(PreparedStatement statement, int index, Object value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.NULL);
        } else if (value instanceof Boolean booleanValue) {
            statement.setInt(index, booleanValue ? 1 : 0);
        } else {
            statement.setObject(index, value);
        }
    }

    private static void executeDelete(Connection connection, String sql, String userId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, userId);
            statement.executeUpdate();
        }
    }

    private static List<Map<String, Object>> query(
            Connection connection,
            String sql,
            List<String> parameters,
            RowMapper mapper) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.size(); index++) {
                statement.setString(index + 1, parameters.get(index));
            }
            try (ResultSet rows = statement.executeQuery()) {
                List<Map<String, Object>> result = new ArrayList<>();
                while (rows.next()) {
                    result.add(mapper.map(rows));
                }
                return List.copyOf(result);
            }
        }
    }

    private static Map<String, Object> row(Object... entries) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int index = 0; index < entries.length; index += 2) {
            row.put((String) entries[index], entries[index + 1]);
        }
        return row;
    }

    @FunctionalInterface
    private interface RowMapper {

        Map<String, Object> map(ResultSet rows) throws SQLException;
    }
}
