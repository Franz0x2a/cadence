package com.cadence.api.db;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
class SqliteDriverContractTest {

    private static final String USER_ID = "sqlite-contract-user";
    private static final String TASK_ID = "sqlite-contract-task";
    private static final String REMINDER_AT = "2026-07-11T01:00:00Z";
    private static final String CHANNEL = "telegram";
    private static final String NOW = Instant.parse("2026-07-11T00:00:00Z").toString();

    @Inject
    DataSource dataSource;

    @Inject
    Database database;

    @BeforeEach
    void resetFixture() throws SQLException {
        TestDatabaseCleaner.clean(database);
    }

    @AfterEach
    void cleanFixture() throws SQLException {
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void configuresEveryPooledConnectionForSqliteSafety() throws SQLException {
        try (Connection first = dataSource.getConnection();
                Connection second = dataSource.getConnection()) {
            assertSqlitePragmas(first);
            assertSqlitePragmas(second);
        }
    }

    @Test
    void rejectsForeignKeyViolations() throws SQLException {
        SQLException error = assertThrows(SQLException.class, () -> database.transaction(connection -> {
            connection.createStatement().executeUpdate("""
                    INSERT INTO reminder_deliveries (
                        id, user_id, task_id, reminder_at, channel, status, attempt_count, created_at
                    ) VALUES (
                        'delivery-fk-contract', 'missing-user', 'missing-task',
                        '2026-07-11T01:00:00Z', 'telegram', 'pending', 0, '2026-07-11T00:00:00Z'
                    )
                    """);
            return null;
        }));

        assertTrue(error.getMessage().toLowerCase(Locale.ROOT).contains("foreign key"));
    }

    @Test
    void rollsBackFailedTransactions() throws SQLException {
        assertThrows(IllegalStateException.class, () -> database.transaction(connection -> {
            insertUser(connection, "rollback-user", "rollback@example.com");
            throw new IllegalStateException("force rollback");
        }));

        long count = database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT count(*) FROM users WHERE id = ?")) {
                statement.setString(1, "rollback-user");
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return resultSet.getLong(1);
                }
            }
        });
        assertEquals(0, count);
    }

    @Test
    void immediateTransactionAcquiresWriteLockBeforeWorkAndCommits() throws SQLException {
        database.immediateTransaction(connection -> {
            try (Connection contender = dataSource.getConnection();
                    var configure = contender.createStatement();
                    var begin = contender.createStatement()) {
                configure.execute("PRAGMA busy_timeout = 0");
                try {
                    SQLException lockFailure = assertThrows(SQLException.class,
                            () -> begin.execute("BEGIN IMMEDIATE"));
                    String message = lockFailure.getMessage().toLowerCase(Locale.ROOT);
                    assertTrue(message.contains("locked") || message.contains("busy"), message);
                } finally {
                    configure.execute("PRAGMA busy_timeout = 5000");
                }
            }
            insertUser(connection, "immediate-commit-user", "immediate-commit@example.com");
            return null;
        });

        assertEquals(1, userCount("immediate-commit-user"));
    }

    @Test
    void immediateTransactionRollsBackFailedWork() throws SQLException {
        assertThrows(IllegalStateException.class, () -> database.immediateTransaction(connection -> {
            insertUser(connection, "immediate-rollback-user", "immediate-rollback@example.com");
            throw new IllegalStateException("force rollback");
        }));

        assertEquals(0, userCount("immediate-rollback-user"));
    }

    @Test
    void reminderDeliveryClaimUsesConditionalUpsertAndReturning() throws SQLException {
        database.transaction(connection -> {
            insertUser(connection, USER_ID, "claim@example.com");
            try (var statement = connection.prepareStatement("""
                    INSERT INTO tasks (id, user_id, title, sort_order, created_at, updated_at)
                    VALUES (?, ?, 'Claim contract', 0, ?, ?)
                    """)) {
                statement.setString(1, TASK_ID);
                statement.setString(2, USER_ID);
                statement.setString(3, NOW);
                statement.setString(4, NOW);
                statement.executeUpdate();
            }
            return null;
        });

        Optional<String> firstClaim = claimDelivery("first-delivery");
        assertEquals(Optional.of("first-delivery"), firstClaim);

        database.transaction(connection -> {
            try (var statement = connection.prepareStatement(
                    "UPDATE reminder_deliveries SET status = 'sent' WHERE id = ?")) {
                statement.setString(1, firstClaim.orElseThrow());
                statement.executeUpdate();
            }
            return null;
        });

        assertTrue(claimDelivery("second-delivery").isEmpty());
    }

    private Optional<String> claimDelivery(String deliveryId) throws SQLException {
        return database.transaction(connection -> {
            String sql = """
                    INSERT INTO reminder_deliveries (
                        id, user_id, task_id, reminder_at, channel, status,
                        attempt_count, last_error, sent_at, created_at
                    ) VALUES (?, ?, ?, ?, ?, 'processing', 1, NULL, NULL, ?)
                    ON CONFLICT(task_id, reminder_at, channel) DO UPDATE SET
                        status = excluded.status,
                        attempt_count = reminder_deliveries.attempt_count + 1,
                        created_at = excluded.created_at
                    WHERE reminder_deliveries.status != 'sent'
                    RETURNING id
                    """;
            try (var statement = connection.prepareStatement(sql)) {
                statement.setString(1, deliveryId);
                statement.setString(2, USER_ID);
                statement.setString(3, TASK_ID);
                statement.setString(4, REMINDER_AT);
                statement.setString(5, CHANNEL);
                statement.setString(6, NOW);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next() ? Optional.of(resultSet.getString(1)) : Optional.empty();
                }
            }
        });
    }

    private static void insertUser(Connection connection, String id, String email) throws SQLException {
        try (var statement = connection.prepareStatement("""
                INSERT INTO users (id, email, password_hash, display_name, role, created_at, updated_at)
                VALUES (?, ?, 'hash', 'SQLite Contract', 'user', ?, ?)
                """)) {
            statement.setString(1, id);
            statement.setString(2, email);
            statement.setString(3, NOW);
            statement.setString(4, NOW);
            statement.executeUpdate();
        }
    }

    private long userCount(String userId) throws SQLException {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement("SELECT count(*) FROM users WHERE id = ?")) {
                statement.setString(1, userId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return resultSet.getLong(1);
                }
            }
        });
    }

    private static void assertSqlitePragmas(Connection connection) throws SQLException {
        assertEquals(1, pragmaInt(connection, "foreign_keys"));
        assertEquals(5000, pragmaInt(connection, "busy_timeout"));
        assertEquals("wal", pragmaText(connection, "journal_mode").toLowerCase(Locale.ROOT));
    }

    private static int pragmaInt(Connection connection, String name) throws SQLException {
        try (ResultSet resultSet = connection.createStatement().executeQuery("PRAGMA " + name)) {
            assertTrue(resultSet.next());
            return resultSet.getInt(1);
        }
    }

    private static String pragmaText(Connection connection, String name) throws SQLException {
        try (ResultSet resultSet = connection.createStatement().executeQuery("PRAGMA " + name)) {
            assertTrue(resultSet.next());
            String value = resultSet.getString(1);
            assertFalse(value.isBlank());
            return value;
        }
    }
}
