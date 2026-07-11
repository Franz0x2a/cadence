package com.cadence.api.db;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;

class DatabaseTransactionTest {

    @Test
    void skipsAutoCommitResetWhenRollbackFails() {
        IllegalStateException primaryFailure = new IllegalStateException("work failed");
        SQLException rollbackFailure = new SQLException("rollback failed");
        SQLException resetFailure = new SQLException("reset must not be attempted");
        SQLException abortFailure = new SQLException("abort failed");
        SQLException closeFailure = new SQLException("close failed");
        FakeConnection fake = new FakeConnection(
                rollbackFailure, resetFailure, abortFailure, closeFailure);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> database(fake.connection()).transaction(connection -> {
                    throw primaryFailure;
                }));

        assertSame(primaryFailure, thrown);
        assertArrayEquals(
                new Throwable[] { rollbackFailure, abortFailure, closeFailure },
                thrown.getSuppressed());
        assertFalse(fake.resetAttempted);
        assertTrue(fake.aborted);
        assertTrue(fake.closed);
    }

    @Test
    void restoresAutoCommitAfterSuccessfulRollback() {
        IllegalStateException primaryFailure = new IllegalStateException("work failed");
        FakeConnection fake = new FakeConnection(null, null, null, null);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> database(fake.connection()).transaction(connection -> {
                    throw primaryFailure;
                }));

        assertSame(primaryFailure, thrown);
        assertTrue(fake.resetAttempted);
        assertFalse(fake.aborted);
        assertTrue(fake.closed);
    }

    @Test
    void abortsConnectionWhenResetFailsAfterSuccessfulWork() {
        SQLException resetFailure = new SQLException("reset failed");
        FakeConnection fake = new FakeConnection(null, resetFailure, null, null);

        SQLException thrown = assertThrows(SQLException.class,
                () -> database(fake.connection()).transaction(connection -> "result"));

        assertSame(resetFailure, thrown);
        assertTrue(fake.aborted);
        assertTrue(fake.closed);
    }

    private static Database database(Connection connection) {
        DataSource dataSource = (DataSource) Proxy.newProxyInstance(
                DataSource.class.getClassLoader(),
                new Class<?>[] { DataSource.class },
                (proxy, method, arguments) -> {
                    if (method.getName().equals("getConnection")) {
                        return connection;
                    }
                    return defaultValue(method.getReturnType());
                });
        Database database = new Database();
        database.dataSource = dataSource;
        return database;
    }

    private static Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        return 0;
    }

    private static final class FakeConnection implements InvocationHandler {

        private final SQLException rollbackFailure;
        private final SQLException resetFailure;
        private final SQLException abortFailure;
        private final SQLException closeFailure;
        private boolean autoCommit = true;
        private boolean resetAttempted;
        private boolean aborted;
        private boolean closed;

        private FakeConnection(
                SQLException rollbackFailure,
                SQLException resetFailure,
                SQLException abortFailure,
                SQLException closeFailure) {
            this.rollbackFailure = rollbackFailure;
            this.resetFailure = resetFailure;
            this.abortFailure = abortFailure;
            this.closeFailure = closeFailure;
        }

        private Connection connection() {
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[] { Connection.class },
                    this);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
            return switch (method.getName()) {
                case "getAutoCommit" -> autoCommit;
                case "setAutoCommit" -> setAutoCommit((boolean) arguments[0]);
                case "commit" -> null;
                case "rollback" -> fail(rollbackFailure);
                case "abort" -> abort();
                case "close" -> close();
                case "isClosed" -> closed;
                case "toString" -> "FakeConnection";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == arguments[0];
                default -> defaultValue(method.getReturnType());
            };
        }

        private Object setAutoCommit(boolean requestedAutoCommit) throws SQLException {
            if (requestedAutoCommit && !autoCommit) {
                resetAttempted = true;
                if (resetFailure != null) {
                    throw resetFailure;
                }
            }
            autoCommit = requestedAutoCommit;
            return null;
        }

        private Object abort() throws SQLException {
            aborted = true;
            return fail(abortFailure);
        }

        private Object close() throws SQLException {
            closed = true;
            return fail(closeFailure);
        }

        private static Object fail(SQLException failure) throws SQLException {
            if (failure != null) {
                throw failure;
            }
            return null;
        }
    }
}
