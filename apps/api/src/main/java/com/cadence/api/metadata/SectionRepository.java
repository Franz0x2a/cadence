package com.cadence.api.metadata;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class SectionRepository {

    private final Database database;

    @Inject
    public SectionRepository(Database database) {
        this.database = database;
    }

    public boolean activeListExists(String userId, String listId) {
        try {
            return database.read(connection -> activeListExists(connection, userId, listId));
        } catch (SQLException error) {
            throw failure("query list", error);
        }
    }

    public List<SectionRow> findByList(String userId, String listId) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement(
                        "select id, user_id, list_id, name, sort_order, created_at, updated_at "
                                + "from sections where user_id = ? and list_id = ? order by sort_order")) {
                    statement.setString(1, userId);
                    statement.setString(2, listId);
                    try (var rows = statement.executeQuery()) {
                        List<SectionRow> result = new ArrayList<>();
                        while (rows.next()) {
                            result.add(map(rows));
                        }
                        return List.copyOf(result);
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("query sections", error);
        }
    }

    public boolean insert(SectionRow section) {
        try {
            return database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "insert into sections (id, user_id, list_id, name, sort_order, created_at, updated_at) "
                                + "select ?, ?, ?, ?, ?, ?, ? "
                                + "where exists (select 1 from lists "
                                + "where id = ? and user_id = ? and archived_at is null)")) {
                    statement.setString(1, section.id());
                    statement.setString(2, section.userId());
                    statement.setString(3, section.listId());
                    statement.setString(4, section.name());
                    statement.setLong(5, section.sortOrder());
                    statement.setString(6, section.createdAt());
                    statement.setString(7, section.updatedAt());
                    statement.setString(8, section.listId());
                    statement.setString(9, section.userId());
                    return statement.executeUpdate() == 1;
                }
            });
        } catch (SQLException error) {
            throw failure("insert section", error);
        }
    }

    public boolean updateName(String userId, String sectionId, String name, String updatedAt) {
        try {
            return database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "update sections set name = ?, updated_at = ? where id = ? and user_id = ? "
                                + "and exists (select 1 from lists l where l.id = sections.list_id "
                                + "and l.user_id = ? and l.archived_at is null)")) {
                    statement.setString(1, name);
                    statement.setString(2, updatedAt);
                    statement.setString(3, sectionId);
                    statement.setString(4, userId);
                    statement.setString(5, userId);
                    return statement.executeUpdate() == 1;
                }
            });
        } catch (SQLException error) {
            throw failure("update section", error);
        }
    }

    public ReorderResult reorder(String userId, String listId, List<String> ids, String updatedAt) {
        try {
            return database.transaction(connection -> {
                if (!activeListExists(connection, userId, listId)) {
                    return ReorderResult.LIST_NOT_FOUND;
                }
                if (countOwnedInList(connection, userId, listId, ids) != ids.size()) {
                    return ReorderResult.INVALID_SECTIONS;
                }
                try (var statement = connection.prepareStatement(
                        "update sections set sort_order = ?, updated_at = ? "
                                + "where id = ? and user_id = ? and list_id = ?")) {
                    for (int index = 0; index < ids.size(); index++) {
                        statement.setLong(1, (index + 1L) * 1000L);
                        statement.setString(2, updatedAt);
                        statement.setString(3, ids.get(index));
                        statement.setString(4, userId);
                        statement.setString(5, listId);
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
                return ReorderResult.UPDATED;
            });
        } catch (SQLException error) {
            throw failure("reorder sections", error);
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

    private static int countOwnedInList(Connection connection, String userId, String listId, List<String> ids)
            throws SQLException {
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        String sql = "select count(*) from sections where user_id = ? and list_id = ? and id in ("
                + placeholders + ")";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, userId);
            statement.setString(2, listId);
            for (int index = 0; index < ids.size(); index++) {
                statement.setString(index + 3, ids.get(index));
            }
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getInt(1) : 0;
            }
        }
    }

    private static SectionRow map(ResultSet rows) throws SQLException {
        return new SectionRow(
                rows.getString("id"),
                rows.getString("user_id"),
                rows.getString("list_id"),
                rows.getString("name"),
                rows.getLong("sort_order"),
                rows.getString("created_at"),
                rows.getString("updated_at"));
    }

    private static IllegalStateException failure(String operation, SQLException error) {
        return new IllegalStateException("Unable to " + operation, error);
    }

    public enum ReorderResult {
        UPDATED,
        LIST_NOT_FOUND,
        INVALID_SECTIONS
    }

    public record SectionRow(
            String id,
            String userId,
            String listId,
            String name,
            long sortOrder,
            String createdAt,
            String updatedAt) {
    }
}
