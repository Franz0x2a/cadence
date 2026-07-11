package com.cadence.api.security;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class UserRepository {

    private final Database database;

    @Inject
    public UserRepository(Database database) {
        this.database = database;
    }

    public Optional<UserRecord> findByNormalizedEmail(String email) {
        return queryOne("select id, email, password_hash, display_name, role, created_at, updated_at "
                + "from users where email = ? limit 1", email);
    }

    public Optional<UserRecord> findById(String id) {
        return queryOne("select id, email, password_hash, display_name, role, created_at, updated_at "
                + "from users where id = ? limit 1", id);
    }

    public long countUsers() {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("select count(*) from users");
                        var rows = statement.executeQuery()) {
                    return rows.next() ? rows.getLong(1) : 0L;
                }
            });
        } catch (SQLException error) {
            throw failure("count users", error);
        }
    }

    public void insert(UserRecord user) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "insert into users (id, email, password_hash, display_name, role, created_at, updated_at) "
                                + "values (?, ?, ?, ?, ?, ?, ?)")) {
                    statement.setString(1, user.id());
                    statement.setString(2, user.email());
                    statement.setString(3, user.passwordHash());
                    statement.setString(4, user.displayName());
                    statement.setString(5, user.role());
                    statement.setString(6, user.createdAt());
                    statement.setString(7, user.updatedAt());
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("insert user", error);
        }
    }

    public void updatePasswordHash(String id, String passwordHash, String updatedAt) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "update users set password_hash = ?, updated_at = ? where id = ?")) {
                    statement.setString(1, passwordHash);
                    statement.setString(2, updatedAt);
                    statement.setString(3, id);
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("update user password", error);
        }
    }

    private Optional<UserRecord> queryOne(String sql, String value) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement(sql)) {
                    statement.setString(1, value);
                    try (var rows = statement.executeQuery()) {
                        return rows.next() ? Optional.of(map(rows)) : Optional.empty();
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("query user", error);
        }
    }

    private static UserRecord map(ResultSet rows) throws SQLException {
        return new UserRecord(
                rows.getString("id"),
                rows.getString("email"),
                rows.getString("password_hash"),
                rows.getString("display_name"),
                rows.getString("role"),
                rows.getString("created_at"),
                rows.getString("updated_at"));
    }

    private static IllegalStateException failure(String operation, SQLException error) {
        return new IllegalStateException("Unable to " + operation, error);
    }
}
