package com.cadence.api.metadata;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ListRepository {

    private final Database database;

    @Inject
    public ListRepository(Database database) {
        this.database = database;
    }

    public List<ListRow> findActiveByUser(String userId) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement(
                        "select id, user_id, name, color, sort_order, archived_at, created_at, updated_at "
                                + "from lists where user_id = ? and archived_at is null order by sort_order")) {
                    statement.setString(1, userId);
                    try (var rows = statement.executeQuery()) {
                        List<ListRow> result = new ArrayList<>();
                        while (rows.next()) {
                            result.add(map(rows));
                        }
                        return List.copyOf(result);
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("query lists", error);
        }
    }

    public boolean activeExists(String userId, String listId) {
        try {
            return database.read(connection -> activeExists(connection, userId, listId));
        } catch (SQLException error) {
            throw failure("query list", error);
        }
    }

    public void insert(ListRow list) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "insert into lists "
                                + "(id, user_id, name, color, sort_order, archived_at, created_at, updated_at) "
                                + "values (?, ?, ?, ?, ?, ?, ?, ?)")) {
                    statement.setString(1, list.id());
                    statement.setString(2, list.userId());
                    statement.setString(3, list.name());
                    statement.setString(4, list.color());
                    statement.setLong(5, list.sortOrder());
                    statement.setString(6, list.archivedAt());
                    statement.setString(7, list.createdAt());
                    statement.setString(8, list.updatedAt());
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("insert list", error);
        }
    }

    public void update(String userId, String listId, ListPatch patch, String updatedAt) {
        StringBuilder sql = new StringBuilder("update lists set ");
        if (patch.updateName()) {
            sql.append("name = ?, ");
        }
        if (patch.updateColor()) {
            sql.append("color = ?, ");
        }
        sql.append("updated_at = ? where id = ? and user_id = ? and archived_at is null");

        try {
            database.transaction(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                    int index = 1;
                    if (patch.updateName()) {
                        statement.setString(index++, patch.name());
                    }
                    if (patch.updateColor()) {
                        statement.setString(index++, patch.color());
                    }
                    statement.setString(index++, updatedAt);
                    statement.setString(index++, listId);
                    statement.setString(index, userId);
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("update list", error);
        }
    }

    public void archive(String userId, String listId, String now) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "update lists set archived_at = ?, updated_at = ? "
                                + "where id = ? and user_id = ? and archived_at is null")) {
                    statement.setString(1, now);
                    statement.setString(2, now);
                    statement.setString(3, listId);
                    statement.setString(4, userId);
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("archive list", error);
        }
    }

    public boolean reorder(String userId, List<String> ids, String updatedAt) {
        try {
            return database.transaction(connection -> {
                if (countActiveOwned(connection, userId, ids) != ids.size()) {
                    return false;
                }
                try (var statement = connection.prepareStatement(
                        "update lists set sort_order = ?, updated_at = ? "
                                + "where id = ? and user_id = ? and archived_at is null")) {
                    for (int index = 0; index < ids.size(); index++) {
                        statement.setLong(1, (index + 1L) * 1000L);
                        statement.setString(2, updatedAt);
                        statement.setString(3, ids.get(index));
                        statement.setString(4, userId);
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
                return true;
            });
        } catch (SQLException error) {
            throw failure("reorder lists", error);
        }
    }

    private static boolean activeExists(Connection connection, String userId, String listId) throws SQLException {
        try (var statement = connection.prepareStatement(
                "select 1 from lists where id = ? and user_id = ? and archived_at is null limit 1")) {
            statement.setString(1, listId);
            statement.setString(2, userId);
            try (var rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static int countActiveOwned(Connection connection, String userId, List<String> ids) throws SQLException {
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        String sql = "select count(*) from lists where user_id = ? and archived_at is null and id in ("
                + placeholders + ")";
        try (var statement = connection.prepareStatement(sql)) {
            statement.setString(1, userId);
            for (int index = 0; index < ids.size(); index++) {
                statement.setString(index + 2, ids.get(index));
            }
            try (var rows = statement.executeQuery()) {
                return rows.next() ? rows.getInt(1) : 0;
            }
        }
    }

    private static ListRow map(ResultSet rows) throws SQLException {
        return new ListRow(
                rows.getString("id"),
                rows.getString("user_id"),
                rows.getString("name"),
                rows.getString("color"),
                rows.getLong("sort_order"),
                rows.getString("archived_at"),
                rows.getString("created_at"),
                rows.getString("updated_at"));
    }

    private static IllegalStateException failure(String operation, SQLException error) {
        return new IllegalStateException("Unable to " + operation, error);
    }

    public record ListRow(
            String id,
            String userId,
            String name,
            String color,
            long sortOrder,
            String archivedAt,
            String createdAt,
            String updatedAt) {
    }

    public record ListPatch(boolean updateName, String name, boolean updateColor, String color) {
    }
}
