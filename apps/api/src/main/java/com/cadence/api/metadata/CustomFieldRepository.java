package com.cadence.api.metadata;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CustomFieldRepository {

    private final Database database;

    @Inject
    public CustomFieldRepository(Database database) {
        this.database = database;
    }

    public FieldListResult findByActiveList(String userId, String listId) {
        try {
            return database.transaction(connection -> {
                if (!activeListExists(connection, userId, listId)) {
                    return new FieldListResult(false, List.of());
                }
                try (var statement = connection.prepareStatement(
                        "select id, user_id, list_id, name, type, options_json, sort_order, created_at, updated_at "
                                + "from custom_field_definitions where user_id = ? and list_id = ? "
                                + "order by sort_order")) {
                    statement.setString(1, userId);
                    statement.setString(2, listId);
                    try (var rows = statement.executeQuery()) {
                        List<CustomFieldRow> result = new ArrayList<>();
                        while (rows.next()) {
                            result.add(map(rows));
                        }
                        return new FieldListResult(true, List.copyOf(result));
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("query custom fields", error);
        }
    }

    public boolean activeListExists(String userId, String listId) {
        try {
            return database.read(connection -> activeListExists(connection, userId, listId));
        } catch (SQLException error) {
            throw failure("query list", error);
        }
    }

    public boolean activeFieldExists(String userId, String fieldId) {
        try {
            return database.read(connection -> findActiveFieldState(connection, userId, fieldId) != null);
        } catch (SQLException error) {
            throw failure("query custom field", error);
        }
    }

    public boolean insert(CustomFieldRow field) {
        try {
            return database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "insert into custom_field_definitions "
                                + "(id, user_id, list_id, name, type, options_json, sort_order, created_at, updated_at) "
                                + "select ?, ?, ?, ?, ?, ?, ?, ?, ? "
                                + "where exists (select 1 from lists "
                                + "where id = ? and user_id = ? and archived_at is null)")) {
                    statement.setString(1, field.id());
                    statement.setString(2, field.userId());
                    statement.setString(3, field.listId());
                    statement.setString(4, field.name());
                    statement.setString(5, field.type());
                    statement.setString(6, field.optionsJson());
                    statement.setLong(7, field.sortOrder());
                    statement.setString(8, field.createdAt());
                    statement.setString(9, field.updatedAt());
                    statement.setString(10, field.listId());
                    statement.setString(11, field.userId());
                    return statement.executeUpdate() == 1;
                }
            });
        } catch (SQLException error) {
            throw failure("insert custom field", error);
        }
    }

    public UpdateResult update(
            String userId,
            String fieldId,
            String name,
            String type,
            String optionsJson,
            String updatedAt) {
        try {
            return database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "update custom_field_definitions "
                                + "set name = ?, type = ?, options_json = ?, updated_at = ? "
                                + "where id = ? and user_id = ? "
                                + "and exists (select 1 from lists "
                                + "where lists.id = custom_field_definitions.list_id "
                                + "and lists.user_id = ? and lists.archived_at is null) "
                                + "and (custom_field_definitions.type = ? "
                                + "or not exists (select 1 from custom_field_values "
                                + "where custom_field_values.field_id = custom_field_definitions.id))")) {
                    statement.setString(1, name);
                    statement.setString(2, type);
                    statement.setString(3, optionsJson);
                    statement.setString(4, updatedAt);
                    statement.setString(5, fieldId);
                    statement.setString(6, userId);
                    statement.setString(7, userId);
                    statement.setString(8, type);
                    if (statement.executeUpdate() == 1) {
                        return UpdateResult.UPDATED;
                    }
                }

                FieldState state = findActiveFieldState(connection, userId, fieldId);
                if (state == null) {
                    return UpdateResult.NOT_FOUND;
                }
                if (state.hasValues() && !state.type().equals(type)) {
                    return UpdateResult.TYPE_IN_USE;
                }
                return UpdateResult.UPDATED;
            });
        } catch (SQLException error) {
            throw failure("update custom field", error);
        }
    }

    public DeleteResult delete(String userId, String fieldId) {
        try {
            return database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "delete from custom_field_definitions "
                                + "where id = ? and user_id = ? "
                                + "and exists (select 1 from lists "
                                + "where lists.id = custom_field_definitions.list_id "
                                + "and lists.user_id = ? and lists.archived_at is null)")) {
                    statement.setString(1, fieldId);
                    statement.setString(2, userId);
                    statement.setString(3, userId);
                    return statement.executeUpdate() == 1 ? DeleteResult.DELETED : DeleteResult.NOT_FOUND;
                } catch (SQLiteException error) {
                    if (error.getResultCode() == SQLiteErrorCode.SQLITE_CONSTRAINT_FOREIGNKEY) {
                        return DeleteResult.IN_USE;
                    }
                    throw error;
                }
            });
        } catch (SQLException error) {
            throw failure("delete custom field", error);
        }
    }

    private static boolean activeListExists(Connection connection, String userId, String listId) throws SQLException {
        try (var statement = connection.prepareStatement(
                "select 1 from lists where id = ? and user_id = ? and archived_at is null limit 1")) {
            statement.setString(1, listId);
            statement.setString(2, userId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static FieldState findActiveFieldState(Connection connection, String userId, String fieldId)
            throws SQLException {
        try (var statement = connection.prepareStatement(
                "select custom_field_definitions.type, "
                        + "exists (select 1 from custom_field_values "
                        + "where custom_field_values.field_id = custom_field_definitions.id) as has_values "
                        + "from custom_field_definitions "
                        + "inner join lists on lists.id = custom_field_definitions.list_id "
                        + "where custom_field_definitions.id = ? "
                        + "and custom_field_definitions.user_id = ? "
                        + "and lists.user_id = ? and lists.archived_at is null limit 1")) {
            statement.setString(1, fieldId);
            statement.setString(2, userId);
            statement.setString(3, userId);
            try (var rows = statement.executeQuery()) {
                return rows.next() ? new FieldState(rows.getString("type"), rows.getBoolean("has_values")) : null;
            }
        }
    }

    private static CustomFieldRow map(ResultSet rows) throws SQLException {
        return new CustomFieldRow(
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

    private static IllegalStateException failure(String operation, SQLException error) {
        return new IllegalStateException("Unable to " + operation, error);
    }

    public enum UpdateResult {
        UPDATED,
        NOT_FOUND,
        TYPE_IN_USE
    }

    public enum DeleteResult {
        DELETED,
        NOT_FOUND,
        IN_USE
    }

    public record FieldListResult(boolean listFound, List<CustomFieldRow> customFields) {
    }

    public record CustomFieldRow(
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

    private record FieldState(String type, boolean hasValues) {
    }
}
