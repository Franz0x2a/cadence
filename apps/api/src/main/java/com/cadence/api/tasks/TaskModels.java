package com.cadence.api.tasks;

import java.util.List;

public final class TaskModels {

    private TaskModels() {
    }

    public record TaskReadDto(
            String id,
            String title,
            String status,
            String priority,
            String dueDate,
            String listId,
            String sectionId,
            String notes,
            String reminderAt,
            String completedAt,
            long sortOrder) {
    }

    public record ListQuery(
            String view,
            String listId,
            String date,
            String upcomingEndDate) {
    }

    public record ListResult(boolean listFound, List<TaskReadDto> tasks) {

        public ListResult {
            tasks = List.copyOf(tasks);
        }
    }

    public record CreateTaskValues(
            String id,
            String userId,
            String listId,
            String sectionId,
            String title,
            String notes,
            String priority,
            String dueDate,
            String reminderAt,
            long sortOrder,
            String now) {
    }

    public enum CreateOutcome {
        CREATED,
        LIST_NOT_FOUND,
        INVALID_SECTION
    }

    public record ReorderInput(
            String listId,
            String sectionId,
            List<String> orderedTaskIds) {

        public ReorderInput {
            orderedTaskIds = List.copyOf(orderedTaskIds);
        }
    }

    public enum ReorderOutcome {
        REORDERED,
        INVALID_OWNERSHIP,
        CROSS_CONTAINER,
        INCOMPLETE_CONTAINER
    }

    public record LifecycleTask(
            String id,
            String userId,
            String listId,
            String sectionId,
            String title,
            String notes,
            String priority,
            String dueDate,
            String repeatRuleId) {
    }

    public record CompleteAttempt(CompleteOutcome outcome, LifecycleTask task) {
    }

    public enum CompleteOutcome {
        COMPLETED,
        NOT_FOUND,
        ALREADY_COMPLETED
    }

    public record CompleteResult(String id, String nextTaskId) {
    }

    public record SuccessorValues(
            String id,
            String userId,
            String listId,
            String sectionId,
            String title,
            String notes,
            String priority,
            String dueDate,
            long sortOrder,
            String repeatRuleId,
            String now) {
    }

    public enum ReopenOutcome {
        REOPENED,
        NOT_FOUND,
        REPEATING_COMPLETED
    }

    public enum DeleteOutcome {
        DELETED,
        NOT_FOUND
    }
}
