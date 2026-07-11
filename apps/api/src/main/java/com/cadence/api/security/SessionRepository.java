package com.cadence.api.security;

import java.sql.SQLException;
import java.util.Optional;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class SessionRepository {

    private final Database database;

    @Inject
    public SessionRepository(Database database) {
        this.database = database;
    }

    void insert(SessionRecord session) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement(
                        "insert into sessions (id, user_id, token_hash, expires_at, created_at) values (?, ?, ?, ?, ?)")) {
                    statement.setString(1, session.id());
                    statement.setString(2, session.userId());
                    statement.setString(3, session.tokenHash());
                    statement.setString(4, session.expiresAt());
                    statement.setString(5, session.createdAt());
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("insert session", error);
        }
    }

    Optional<String> findValidUserId(String tokenHash, String now) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement(
                        "select user_id from sessions where token_hash = ? and expires_at > ? limit 1")) {
                    statement.setString(1, tokenHash);
                    statement.setString(2, now);
                    try (var rows = statement.executeQuery()) {
                        return rows.next() ? Optional.of(rows.getString("user_id")) : Optional.empty();
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("query session", error);
        }
    }

    void deleteByTokenHash(String tokenHash) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement("delete from sessions where token_hash = ?")) {
                    statement.setString(1, tokenHash);
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("delete session", error);
        }
    }

    private static IllegalStateException failure(String operation, SQLException error) {
        return new IllegalStateException("Unable to " + operation, error);
    }
}
