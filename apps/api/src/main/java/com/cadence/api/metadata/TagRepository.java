package com.cadence.api.metadata;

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
public class TagRepository {

    private final Database database;

    @Inject
    public TagRepository(Database database) {
        this.database = database;
    }

    public List<TagRow> findByUser(String userId) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement(
                        "select id, user_id, name, color from tags where user_id = ? order by name")) {
                    statement.setString(1, userId);
                    try (var rows = statement.executeQuery()) {
                        List<TagRow> result = new ArrayList<>();
                        while (rows.next()) {
                            result.add(map(rows));
                        }
                        return List.copyOf(result);
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("query tags", error);
        }
    }

    public void insert(TagRow tag) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "insert into tags (id, user_id, name, color) values (?, ?, ?, ?)")) {
                    statement.setString(1, tag.id());
                    statement.setString(2, tag.userId());
                    statement.setString(3, tag.name());
                    statement.setString(4, tag.color());
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("insert tag", error);
        }
    }

    public boolean update(String userId, String tagId, String name, String color) {
        try {
            return database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "update tags set name = ?, color = ? where id = ? and user_id = ?")) {
                    statement.setString(1, name);
                    statement.setString(2, color);
                    statement.setString(3, tagId);
                    statement.setString(4, userId);
                    return statement.executeUpdate() == 1;
                }
            });
        } catch (SQLException error) {
            throw failure("update tag", error);
        }
    }

    public DeleteResult delete(String userId, String tagId) {
        try {
            return database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "delete from tags where id = ? and user_id = ?")) {
                    statement.setString(1, tagId);
                    statement.setString(2, userId);
                    return statement.executeUpdate() == 1 ? DeleteResult.DELETED : DeleteResult.NOT_FOUND;
                } catch (SQLiteException error) {
                    if (error.getResultCode() == SQLiteErrorCode.SQLITE_CONSTRAINT_FOREIGNKEY) {
                        return DeleteResult.IN_USE;
                    }
                    throw error;
                }
            });
        } catch (SQLException error) {
            throw failure("delete tag", error);
        }
    }

    private static TagRow map(ResultSet rows) throws SQLException {
        return new TagRow(
                rows.getString("id"),
                rows.getString("user_id"),
                rows.getString("name"),
                rows.getString("color"));
    }

    private static IllegalStateException failure(String operation, SQLException error) {
        return new IllegalStateException("Unable to " + operation, error);
    }

    public enum DeleteResult {
        DELETED,
        NOT_FOUND,
        IN_USE
    }

    public record TagRow(String id, String userId, String name, String color) {
    }
}
