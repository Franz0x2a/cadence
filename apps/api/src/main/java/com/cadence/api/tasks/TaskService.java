package com.cadence.api.tasks;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashSet;

import com.cadence.api.common.DateOnly;
import com.cadence.api.common.RepeatCalculator;
import com.cadence.api.common.RepeatCalculator.RepeatRule;
import com.cadence.api.db.Database;
import com.cadence.api.error.ApiException;
import com.cadence.api.tasks.RepeatRuleRepository.RepeatRuleRow;
import com.cadence.api.tasks.TaskModels.CompleteAttempt;
import com.cadence.api.tasks.TaskModels.CompleteOutcome;
import com.cadence.api.tasks.TaskModels.CompleteResult;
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
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class TaskService {

    private final Database database;
    private final TaskRepository repository;
    private final RepeatRuleRepository repeatRules;
    private final ObjectMapper objectMapper;
    private final ObjectReader strictJsonReader;
    private final RepeatCalculator repeatCalculator;

    @Inject
    public TaskService(
            Database database,
            TaskRepository repository,
            RepeatRuleRepository repeatRules,
            ObjectMapper objectMapper) {
        this.database = database;
        this.repository = repository;
        this.repeatRules = repeatRules;
        this.objectMapper = objectMapper;
        this.strictJsonReader = objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
        this.repeatCalculator = new RepeatCalculator();
    }

    public ListResult list(
            String userId,
            String view,
            String listId,
            String requestedDate,
            String timeZone) {
        String date = requestedDate;
        if (("today".equals(view) || "upcoming".equals(view)) && date == null) {
            date = currentDate(timeZone);
        }
        String upcomingEndDate = "upcoming".equals(view)
                ? DateOnly.format(DateOnly.addDays(DateOnly.parse(date), 6))
                : null;

        ListResult result = repository.list(userId, new ListQuery(view, listId, date, upcomingEndDate));
        if (!result.listFound()) {
            throw new ApiException(404, "List not found");
        }
        return result;
    }

    public TaskReadDto requireTask(String userId, String taskId) {
        return repository.findVisible(userId, taskId)
                .orElseThrow(() -> new ApiException(404, "Task not found"));
    }

    public void create(CreateTaskValues values) {
        if (hasValue(values.sectionId()) && !hasValue(values.listId())) {
            throw new ApiException(400, "Section must belong to the selected list");
        }

        CreateOutcome outcome = repository.create(values);
        if (outcome == CreateOutcome.LIST_NOT_FOUND) {
            throw new ApiException(404, "List not found");
        }
        if (outcome == CreateOutcome.INVALID_SECTION) {
            throw new ApiException(400, "Section must belong to the selected list");
        }
    }

    public void reorder(String userId, ReorderInput input, String updatedAt) {
        if (input.orderedTaskIds().size() != new HashSet<>(input.orderedTaskIds()).size()) {
            throw new ApiException(400, "Duplicate task ids are not allowed");
        }

        ReorderOutcome outcome = repository.reorder(userId, input, updatedAt);
        if (outcome == ReorderOutcome.INVALID_OWNERSHIP) {
            throw new ApiException(400, "One or more tasks do not belong to the current user");
        }
        if (outcome == ReorderOutcome.CROSS_CONTAINER) {
            throw new ApiException(400, "Tasks must belong to the same list and section");
        }
        if (outcome == ReorderOutcome.INCOMPLETE_CONTAINER) {
            throw new ApiException(400, "Reorder must include every task in the section");
        }
    }

    public CompleteResult complete(
            String userId,
            String taskId,
            String successorId,
            String completedAt,
            long successorSortOrder,
            String timeZone) {
        try {
            return database.transaction(connection -> {
                CompleteAttempt attempt = repository.completeOpen(connection, userId, taskId, completedAt);
                if (attempt.outcome() == CompleteOutcome.NOT_FOUND) {
                    throw new ApiException(404, "Task not found");
                }
                if (attempt.outcome() == CompleteOutcome.ALREADY_COMPLETED) {
                    throw new ApiException(400, "Task is already completed");
                }

                LifecycleTask task = attempt.task();
                String nextTaskId = null;
                if (task.repeatRuleId() != null) {
                    var repeatRule = repeatRules.findOwned(connection, userId, task.repeatRuleId());
                    if (repeatRule.isPresent()) {
                        RepeatRule rule = validateDatabaseRepeatRule(repeatRule.get());
                        String baseDate = repeatBaseDate(task, rule, completedAt, timeZone);
                        String nextDueDate = repeatCalculator.computeNextDueDate(baseDate, rule);
                        repository.insertSuccessor(connection, new SuccessorValues(
                                successorId,
                                userId,
                                task.listId(),
                                task.sectionId(),
                                task.title(),
                                task.notes(),
                                task.priority(),
                                nextDueDate,
                                successorSortOrder,
                                task.repeatRuleId(),
                                completedAt));
                        nextTaskId = successorId;
                    }
                }
                return new CompleteResult(taskId, nextTaskId);
            });
        } catch (SQLException error) {
            throw new IllegalStateException("Failed to complete task", error);
        }
    }

    public void reopen(String userId, String taskId, String updatedAt) {
        ReopenOutcome outcome = repository.reopen(userId, taskId, updatedAt);
        if (outcome == ReopenOutcome.NOT_FOUND) {
            throw new ApiException(404, "Task not found");
        }
        if (outcome == ReopenOutcome.REPEATING_COMPLETED) {
            throw new ApiException(400, "Repeating tasks cannot be reopened after completion");
        }
    }

    public void softDelete(String userId, String taskId, String deletedAt) {
        if (repository.softDelete(userId, taskId, deletedAt) == DeleteOutcome.NOT_FOUND) {
            throw new ApiException(404, "Task not found");
        }
    }

    private RepeatRule validateDatabaseRepeatRule(RepeatRuleRow row) {
        ObjectNode input = objectMapper.createObjectNode();
        input.put("mode", row.mode());
        input.put("frequency", row.frequency());
        input.put("interval", requireIntegralInt(row.interval()));
        if (row.daysOfWeekJson() != null && !row.daysOfWeekJson().isEmpty()) {
            try {
                JsonNode daysOfWeek = strictJsonReader.readTree(row.daysOfWeekJson());
                input.set("daysOfWeek", daysOfWeek);
            } catch (Exception error) {
                throw invalidRepeatRule();
            }
        }
        if (row.dayOfMonth() != null) {
            input.put("dayOfMonth", requireIntegralInt(row.dayOfMonth()));
        }
        input.put("isMonthEnd", requireBooleanFlag(row.isMonthEnd()));

        try {
            return repeatCalculator.validateRule(input);
        } catch (IllegalArgumentException error) {
            throw invalidRepeatRule();
        }
    }

    private static String repeatBaseDate(
            LifecycleTask task,
            RepeatRule rule,
            String completedAt,
            String timeZone) {
        if ("by_schedule".equals(rule.mode()) && task.dueDate() != null) {
            return task.dueDate();
        }
        return Instant.parse(completedAt).atZone(ZoneId.of(timeZone)).toLocalDate().toString();
    }

    private static ApiException invalidRepeatRule() {
        return new ApiException(400, "Invalid repeat rule");
    }

    private static int requireIntegralInt(Object value) {
        if (!(value instanceof Number number)) {
            throw invalidRepeatRule();
        }
        try {
            return new BigDecimal(number.toString()).intValueExact();
        } catch (NumberFormatException | ArithmeticException error) {
            throw invalidRepeatRule();
        }
    }

    private static boolean requireBooleanFlag(Object value) {
        if (!(value instanceof Byte
                || value instanceof Short
                || value instanceof Integer
                || value instanceof Long)) {
            throw invalidRepeatRule();
        }
        long flag = ((Number) value).longValue();
        if (flag == 0L) {
            return false;
        }
        if (flag == 1L) {
            return true;
        }
        throw invalidRepeatRule();
    }

    private static String currentDate(String timeZone) {
        try {
            return LocalDate.now(ZoneId.of(timeZone)).toString();
        } catch (DateTimeException error) {
            return LocalDate.now(ZoneOffset.UTC).toString();
        }
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isEmpty();
    }
}
