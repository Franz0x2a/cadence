package com.cadence.api.tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.cadence.api.db.Database;
import com.cadence.api.tasks.TaskModels.CreateTaskValues;
import com.cadence.api.tasks.TaskModels.ListQuery;
import com.cadence.api.tasks.TaskModels.ReorderInput;

class TaskRepositoryTransactionBoundaryTest {

    @Test
    void listUsesOneTransactionalReadSnapshot() {
        BoundaryDatabase database = new BoundaryDatabase();
        TaskRepository repository = new TaskRepository(database);

        assertThrows(BoundaryReached.class,
                () -> repository.list("user", new ListQuery(null, null, null, null)));

        assertEquals("transaction", database.boundary);
    }

    @Test
    void createAcquiresTheWriteLockBeforeReading() {
        BoundaryDatabase database = new BoundaryDatabase();
        TaskRepository repository = new TaskRepository(database);
        CreateTaskValues values = new CreateTaskValues(
                "task", "user", null, null, "Title", null, "none", null, null, 1000, "now");

        assertThrows(BoundaryReached.class, () -> repository.create(values));

        assertEquals("immediateTransaction", database.boundary);
    }

    @Test
    void reorderAcquiresTheWriteLockBeforeReading() {
        BoundaryDatabase database = new BoundaryDatabase();
        TaskRepository repository = new TaskRepository(database);
        ReorderInput input = new ReorderInput(null, null, List.of("task"));

        assertThrows(BoundaryReached.class, () -> repository.reorder("user", input, "now"));

        assertEquals("immediateTransaction", database.boundary);
    }

    private static final class BoundaryDatabase extends Database {

        private String boundary;

        @Override
        public <T> T read(SqlWork<T> work) {
            return stopAt("read");
        }

        @Override
        public <T> T transaction(SqlWork<T> work) {
            return stopAt("transaction");
        }

        @Override
        public <T> T immediateTransaction(SqlWork<T> work) {
            return stopAt("immediateTransaction");
        }

        private <T> T stopAt(String selectedBoundary) {
            boundary = selectedBoundary;
            throw new BoundaryReached();
        }
    }

    private static final class BoundaryReached extends RuntimeException {

        private static final long serialVersionUID = 1L;
    }
}
