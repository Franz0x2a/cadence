package com.cadence.api.tasks;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.cadence.api.db.Database;
import com.cadence.api.tasks.TaskModels.CompleteAttempt;
import com.cadence.api.tasks.TaskModels.CompleteOutcome;
import com.cadence.api.tasks.TaskModels.CreateOutcome;
import com.cadence.api.tasks.TaskModels.CreateTaskValues;
import com.cadence.api.tasks.TaskModels.DeleteOutcome;
import com.cadence.api.tasks.TaskModels.LifecycleTask;
import com.cadence.api.tasks.TaskModels.ListQuery;
import com.cadence.api.tasks.TaskModels.ListResult;
import com.cadence.api.tasks.TaskModels.ReorderInput;
import com.cadence.api.tasks.TaskModels.ReorderOutcome;
import com.cadence.api.tasks.TaskModels.ReopenOutcome;
import com.cadence.api.tasks.TaskModels.SuccessorValues;
import com.cadence.api.tasks.TaskModels.TaskReadDto;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class TaskRepository {

    private static final String READ_COLUMNS = """
            id, title, status, priority, due_date, list_id, section_id,
            notes, reminder_at, completed_at, sort_order
            """;

    private final Database database;

    @Inject
    public TaskRepository(Database database) {
        this.database = database;
    }

    public ListResult list(String userId, ListQuery query) {
        try {
            return database.transaction(connection -> {
                if (query.listId() != null && !activeListExists(connection, userId, query.listId())) {
                    return new ListResult(false, List.of());
                }

                StringBuilder sql = new StringBuilder("select ")
                        .append(READ_COLUMNS)
                        .append(" from tasks where user_id = ? and deleted_at is null");
                List<String> parameters = new ArrayList<>();
                parameters.add(userId);

                if (query.listId() != null) {
                    sql.append(" and list_id = ?");
                    parameters.add(query.listId());
                } else if ("inbox".equals(query.view())) {
                    sql.append(" and list_id is null");
                }

                if ("today".equals(query.view())) {
                    sql.append(" and due_date = ?");
                    parameters.add(query.date());
                } else if ("upcoming".equals(query.view())) {
                    sql.append(" and due_date >= ? and due_date <= ?");
                    parameters.add(query.date());
                    parameters.add(query.upcomingEndDate());
                } else if (query.date() != null) {
                    sql.append(" and due_date = ?");
                    parameters.add(query.date());
                }

                sql.append(" order by ")
                        .append("case when status = 'open' then 0 else 1 end, ")
                        .append("case when due_date is null then 1 else 0 end, ")
                        .append("due_date asc, sort_order asc, title asc");

                try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                    for (int index = 0; index < parameters.size(); index++) {
                        statement.setString(index + 1, parameters.get(index));
                    }
                    try (ResultSet rows = statement.executeQuery()) {
                        List<TaskReadDto> tasks = new ArrayList<>();
                        while (rows.next()) {
                            tasks.add(readTask(rows));
                        }
                        return new ListResult(true, tasks);
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("list tasks", error);
        }
    }

    public Optional<TaskReadDto> findVisible(String userId, String taskId) {
        try {
            return database.read(connection -> {
                try (PreparedStatement statement = connection.prepareStatement(
                        "select " + READ_COLUMNS
                                + " from tasks where id = ? and user_id = ? and deleted_at is null limit 1")) {
                    statement.setString(1, taskId);
                    statement.setString(2, userId);
                    try (ResultSet rows = statement.executeQuery()) {
                        return rows.next() ? Optional.of(readTask(rows)) : Optional.empty();
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("read task", error);
        }
    }

    public CreateOutcome create(CreateTaskValues values) {
        try {
            return database.immediateTransaction(connection -> {
                if (hasValue(values.listId()) && !activeListExists(connection, values.userId(), values.listId())) {
                    return CreateOutcome.LIST_NOT_FOUND;
                }
                if (hasValue(values.sectionId())
                        && !ownedSectionMatchesList(
                                connection,
                                values.userId(),
                                values.sectionId(),
                                values.listId())) {
                    return CreateOutcome.INVALID_SECTION;
                }

                try (PreparedStatement statement = connection.prepareStatement("""
                        insert into tasks (
                            id, user_id, list_id, section_id, title, notes, status, priority,
                            due_date, start_at, reminder_at, completed_at, sort_order, repeat_rule_id,
                            created_at, updated_at, deleted_at
                        ) values (?, ?, ?, ?, ?, ?, 'open', ?, ?, null, ?, null, ?, null, ?, ?, null)
                        """)) {
                    statement.setString(1, values.id());
                    statement.setString(2, values.userId());
                    statement.setString(3, values.listId());
                    statement.setString(4, values.sectionId());
                    statement.setString(5, values.title());
                    statement.setString(6, values.notes());
                    statement.setString(7, values.priority());
                    statement.setString(8, values.dueDate());
                    statement.setString(9, values.reminderAt());
                    statement.setLong(10, values.sortOrder());
                    statement.setString(11, values.now());
                    statement.setString(12, values.now());
                    statement.executeUpdate();
                }
                return CreateOutcome.CREATED;
            });
        } catch (SQLException error) {
            throw failure("create task", error);
        }
    }

    public ReorderOutcome reorder(String userId, ReorderInput input, String updatedAt) {
        try {
            return database.immediateTransaction(connection -> {
                List<TaskContainerRow> selectedTasks = findSelectedTasks(
                        connection,
                        userId,
                        input.orderedTaskIds());
                if (selectedTasks.size() != input.orderedTaskIds().size()) {
                    return ReorderOutcome.INVALID_OWNERSHIP;
                }
                if (selectedTasks.stream().anyMatch(task -> !Objects.equals(task.listId(), input.listId())
                        || !Objects.equals(task.sectionId(), input.sectionId()))) {
                    return ReorderOutcome.CROSS_CONTAINER;
                }

                Set<String> containerTaskIds = findContainerTaskIds(
                        connection,
                        userId,
                        input.listId(),
                        input.sectionId());
                if (containerTaskIds.size() != input.orderedTaskIds().size()
                        || !containerTaskIds.containsAll(input.orderedTaskIds())) {
                    return ReorderOutcome.INCOMPLETE_CONTAINER;
                }

                try (PreparedStatement statement = connection.prepareStatement(
                        "update tasks set sort_order = ?, updated_at = ? "
                                + "where id = ? and user_id = ? and deleted_at is null")) {
                    for (int index = 0; index < input.orderedTaskIds().size(); index++) {
                        statement.setLong(1, (index + 1L) * 1000L);
                        statement.setString(2, updatedAt);
                        statement.setString(3, input.orderedTaskIds().get(index));
                        statement.setString(4, userId);
                        if (statement.executeUpdate() != 1) {
                            throw new SQLException("Task changed while reordering");
                        }
                    }
                }
                return ReorderOutcome.REORDERED;
            });
        } catch (SQLException error) {
            throw failure("reorder tasks", error);
        }
    }

    CompleteAttempt completeOpen(
            Connection connection,
            String userId,
            String taskId,
            String completedAt) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                update tasks
                set status = 'completed', completed_at = ?, updated_at = ?
                where id = ? and user_id = ? and status = 'open' and deleted_at is null
                returning id, user_id, list_id, section_id, title, notes, priority, due_date, repeat_rule_id
                """)) {
            statement.setString(1, completedAt);
            statement.setString(2, completedAt);
            statement.setString(3, taskId);
            statement.setString(4, userId);
            try (ResultSet rows = statement.executeQuery()) {
                if (rows.next()) {
                    return new CompleteAttempt(
                            CompleteOutcome.COMPLETED,
                            new LifecycleTask(
                                    rows.getString("id"),
                                    rows.getString("user_id"),
                                    rows.getString("list_id"),
                                    rows.getString("section_id"),
                                    rows.getString("title"),
                                    rows.getString("notes"),
                                    rows.getString("priority"),
                                    rows.getString("due_date"),
                                    rows.getString("repeat_rule_id")));
                }
            }
        }

        return currentTaskExists(connection, userId, taskId)
                ? new CompleteAttempt(CompleteOutcome.ALREADY_COMPLETED, null)
                : new CompleteAttempt(CompleteOutcome.NOT_FOUND, null);
    }

    void insertSuccessor(Connection connection, SuccessorValues values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                insert into tasks (
                    id, user_id, list_id, section_id, title, notes, status, priority,
                    due_date, start_at, reminder_at, completed_at, sort_order, repeat_rule_id,
                    created_at, updated_at, deleted_at
                ) values (?, ?, ?, ?, ?, ?, 'open', ?, ?, null, null, null, ?, ?, ?, ?, null)
                """)) {
            statement.setString(1, values.id());
            statement.setString(2, values.userId());
            statement.setString(3, values.listId());
            statement.setString(4, values.sectionId());
            statement.setString(5, values.title());
            statement.setString(6, values.notes());
            statement.setString(7, values.priority());
            statement.setString(8, values.dueDate());
            statement.setLong(9, values.sortOrder());
            statement.setString(10, values.repeatRuleId());
            statement.setString(11, values.now());
            statement.setString(12, values.now());
            statement.executeUpdate();
        }
    }

    public ReopenOutcome reopen(String userId, String taskId, String updatedAt) {
        try {
            return database.transaction(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        update tasks
                        set status = 'open', completed_at = null, updated_at = ?
                        where id = ? and user_id = ? and deleted_at is null
                          and not (repeat_rule_id is not null and status = 'completed')
                        """)) {
                    statement.setString(1, updatedAt);
                    statement.setString(2, taskId);
                    statement.setString(3, userId);
                    if (statement.executeUpdate() == 1) {
                        return ReopenOutcome.REOPENED;
                    }
                }

                try (PreparedStatement statement = connection.prepareStatement("""
                        select repeat_rule_id, status
                        from tasks
                        where id = ? and user_id = ? and deleted_at is null
                        limit 1
                        """)) {
                    statement.setString(1, taskId);
                    statement.setString(2, userId);
                    try (ResultSet rows = statement.executeQuery()) {
                        if (!rows.next()) {
                            return ReopenOutcome.NOT_FOUND;
                        }
                        return ReopenOutcome.REPEATING_COMPLETED;
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("reopen task", error);
        }
    }

    public DeleteOutcome softDelete(String userId, String taskId, String deletedAt) {
        try {
            return database.transaction(connection -> {
                try (PreparedStatement statement = connection.prepareStatement("""
                        update tasks
                        set deleted_at = ?, updated_at = ?
                        where id = ? and user_id = ? and deleted_at is null
                        """)) {
                    statement.setString(1, deletedAt);
                    statement.setString(2, deletedAt);
                    statement.setString(3, taskId);
                    statement.setString(4, userId);
                    return statement.executeUpdate() == 1
                            ? DeleteOutcome.DELETED
                            : DeleteOutcome.NOT_FOUND;
                }
            });
        } catch (SQLException error) {
            throw failure("delete task", error);
        }
    }

    private static boolean activeListExists(Connection connection, String userId, String listId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "select 1 from lists where id = ? and user_id = ? and archived_at is null limit 1")) {
            statement.setString(1, listId);
            statement.setString(2, userId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static boolean currentTaskExists(Connection connection, String userId, String taskId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "select 1 from tasks where id = ? and user_id = ? and deleted_at is null limit 1")) {
            statement.setString(1, taskId);
            statement.setString(2, userId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static boolean ownedSectionMatchesList(
            Connection connection,
            String userId,
            String sectionId,
            String listId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "select 1 from sections where id = ? and user_id = ? and list_id = ? limit 1")) {
            statement.setString(1, sectionId);
            statement.setString(2, userId);
            statement.setString(3, listId);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static List<TaskContainerRow> findSelectedTasks(
            Connection connection,
            String userId,
            List<String> taskIds) throws SQLException {
        String placeholders = String.join(",", java.util.Collections.nCopies(taskIds.size(), "?"));
        String sql = "select id, list_id, section_id from tasks "
                + "where user_id = ? and deleted_at is null and id in (" + placeholders + ")";
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, userId);
            for (int index = 0; index < taskIds.size(); index++) {
                statement.setString(index + 2, taskIds.get(index));
            }
            try (ResultSet rows = statement.executeQuery()) {
                List<TaskContainerRow> tasks = new ArrayList<>();
                while (rows.next()) {
                    tasks.add(new TaskContainerRow(
                            rows.getString("id"),
                            rows.getString("list_id"),
                            rows.getString("section_id")));
                }
                return tasks;
            }
        }
    }

    private static Set<String> findContainerTaskIds(
            Connection connection,
            String userId,
            String listId,
            String sectionId) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "select id from tasks where user_id = ? and deleted_at is null");
        List<String> parameters = new ArrayList<>();
        parameters.add(userId);
        appendNullableMatch(sql, parameters, "list_id", listId);
        appendNullableMatch(sql, parameters, "section_id", sectionId);

        try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
            for (int index = 0; index < parameters.size(); index++) {
                statement.setString(index + 1, parameters.get(index));
            }
            try (ResultSet rows = statement.executeQuery()) {
                Set<String> ids = new HashSet<>();
                while (rows.next()) {
                    ids.add(rows.getString("id"));
                }
                return ids;
            }
        }
    }

    private static void appendNullableMatch(
            StringBuilder sql,
            List<String> parameters,
            String column,
            String value) {
        if (value == null) {
            sql.append(" and ").append(column).append(" is null");
        } else {
            sql.append(" and ").append(column).append(" = ?");
            parameters.add(value);
        }
    }

    private static TaskReadDto readTask(ResultSet rows) throws SQLException {
        return new TaskReadDto(
                rows.getString("id"),
                rows.getString("title"),
                rows.getString("status"),
                rows.getString("priority"),
                rows.getString("due_date"),
                rows.getString("list_id"),
                rows.getString("section_id"),
                rows.getString("notes"),
                rows.getString("reminder_at"),
                rows.getString("completed_at"),
                rows.getLong("sort_order"));
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isEmpty();
    }

    private static IllegalStateException failure(String action, SQLException error) {
        return new IllegalStateException("Failed to " + action, error);
    }

    private record TaskContainerRow(String id, String listId, String sectionId) {
    }
}
