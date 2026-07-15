package com.cadence.api.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class Database {

    @Inject
    DataSource dataSource;

    public <T> T read(SqlWork<T> work) throws SQLException {
        Objects.requireNonNull(work, "work");
        try (Connection connection = dataSource.getConnection()) {
            return work.apply(connection);
        }
    }

    public <T> T transaction(SqlWork<T> work) throws SQLException {
        Objects.requireNonNull(work, "work");
        Connection connection = dataSource.getConnection();
        T result = null;
        Throwable primaryFailure = null;
        boolean originalAutoCommit = true;
        boolean originalAutoCommitKnown = false;
        boolean transactionStarted = false;
        boolean discardConnection = false;

        try {
            originalAutoCommit = connection.getAutoCommit();
            originalAutoCommitKnown = true;
            connection.setAutoCommit(false);
            transactionStarted = true;
            result = work.apply(connection);
            connection.commit();
        } catch (SQLException | RuntimeException | Error failure) {
            primaryFailure = failure;
            if (transactionStarted) {
                discardConnection = rollbackFailed(connection, primaryFailure);
            } else {
                discardConnection = true;
            }
        }

        if (!discardConnection && originalAutoCommitKnown && originalAutoCommit) {
            try {
                connection.setAutoCommit(true);
            } catch (Throwable resetFailure) {
                primaryFailure = recordFailure(primaryFailure, resetFailure);
                discardConnection = true;
            }
        }

        if (discardConnection) {
            try {
                connection.abort(Runnable::run);
            } catch (Throwable abortFailure) {
                primaryFailure = recordFailure(primaryFailure, abortFailure);
            }
        }

        try {
            connection.close();
        } catch (Throwable closeFailure) {
            primaryFailure = recordFailure(primaryFailure, closeFailure);
        }

        if (primaryFailure != null) {
            rethrow(primaryFailure);
        }
        return result;
    }

    public <T> T immediateTransaction(SqlWork<T> work) throws SQLException {
        Objects.requireNonNull(work, "work");
        Connection connection = dataSource.getConnection();
        T result = null;
        Throwable primaryFailure = null;
        boolean transactionStarted = false;
        boolean discardConnection = false;

        try {
            executeControlSql(connection, "BEGIN IMMEDIATE");
            transactionStarted = true;
            result = work.apply(connection);
            executeControlSql(connection, "COMMIT");
            transactionStarted = false;
        } catch (SQLException | RuntimeException | Error failure) {
            primaryFailure = failure;
            if (transactionStarted) {
                discardConnection = immediateRollbackFailed(connection, primaryFailure);
            } else {
                discardConnection = true;
            }
        }

        if (discardConnection) {
            try {
                connection.abort(Runnable::run);
            } catch (Throwable abortFailure) {
                primaryFailure = recordFailure(primaryFailure, abortFailure);
            }
        }

        try {
            connection.close();
        } catch (Throwable closeFailure) {
            primaryFailure = recordFailure(primaryFailure, closeFailure);
        }

        if (primaryFailure != null) {
            rethrow(primaryFailure);
        }
        return result;
    }

    private static void executeControlSql(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static boolean immediateRollbackFailed(Connection connection, Throwable primaryFailure) {
        try {
            executeControlSql(connection, "ROLLBACK");
            return false;
        } catch (Throwable rollbackFailure) {
            recordFailure(primaryFailure, rollbackFailure);
            return true;
        }
    }

    private static boolean rollbackFailed(Connection connection, Throwable primaryFailure) {
        try {
            connection.rollback();
            return false;
        } catch (Throwable rollbackFailure) {
            recordFailure(primaryFailure, rollbackFailure);
            return true;
        }
    }

    private static Throwable recordFailure(Throwable primaryFailure, Throwable cleanupFailure) {
        if (primaryFailure == null) {
            return cleanupFailure;
        }
        if (primaryFailure != cleanupFailure) {
            primaryFailure.addSuppressed(cleanupFailure);
        }
        return primaryFailure;
    }

    private static void rethrow(Throwable failure) throws SQLException {
        if (failure instanceof SQLException sqlException) {
            throw sqlException;
        }
        if (failure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new SQLException("Unexpected transaction failure", failure);
    }

    @FunctionalInterface
    public interface SqlWork<T> {
        T apply(Connection connection) throws SQLException;
    }
}
