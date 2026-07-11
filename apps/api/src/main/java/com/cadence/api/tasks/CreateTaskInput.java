package com.cadence.api.tasks;

public record CreateTaskInput(
        String listId,
        String sectionId,
        String title,
        String notes,
        String dueDate,
        String reminderAt,
        String priority) {
}
