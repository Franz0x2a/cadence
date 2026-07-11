package com.cadence.api.db;

import java.sql.SQLException;

public final class TestDatabaseCleaner {

    private static final String[] TABLES = {
            "task_tags",
            "custom_field_values",
            "reminder_deliveries",
            "checklist_items",
            "sessions",
            "tasks",
            "custom_field_definitions",
            "sections",
            "repeat_rules",
            "tags",
            "daily_cadences",
            "lists",
            "import_export_jobs",
            "users"
    };

    private TestDatabaseCleaner() {
    }

    public static void clean(Database database) throws SQLException {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                for (String table : TABLES) {
                    statement.executeUpdate("DELETE FROM " + table);
                }
            }
            return null;
        });
    }
}
