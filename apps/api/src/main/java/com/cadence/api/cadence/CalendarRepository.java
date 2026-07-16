package com.cadence.api.cadence;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class CalendarRepository {

    private final Database database;

    @Inject
    public CalendarRepository(Database database) {
        this.database = database;
    }

    public CalendarMonthRows findMonth(String userId, String monthStart, String monthEnd) {
        try {
            return database.transaction(connection -> new CalendarMonthRows(
                    findTaskCounts(connection, userId, monthStart, monthEnd),
                    findCadenceDates(connection, userId, monthStart, monthEnd)));
        } catch (SQLException error) {
            throw new IllegalStateException("Failed to read calendar month", error);
        }
    }

    private static List<TaskDayCounts> findTaskCounts(
            Connection connection,
            String userId,
            String monthStart,
            String monthEnd) throws SQLException {
        try (var statement = connection.prepareStatement("""
                select due_date,
                       count(*) as task_count,
                       sum(case when status = 'completed' then 1 else 0 end) as completed_task_count,
                       sum(case when status = 'open' then 1 else 0 end) as open_task_count
                from tasks
                where user_id = ? and due_date >= ? and due_date <= ? and deleted_at is null
                group by due_date
                order by due_date
                """)) {
            statement.setString(1, userId);
            statement.setString(2, monthStart);
            statement.setString(3, monthEnd);
            try (var rows = statement.executeQuery()) {
                List<TaskDayCounts> result = new ArrayList<>();
                while (rows.next()) {
                    result.add(new TaskDayCounts(
                            rows.getString("due_date"),
                            rows.getInt("task_count"),
                            rows.getInt("completed_task_count"),
                            rows.getInt("open_task_count")));
                }
                return List.copyOf(result);
            }
        }
    }

    private static Set<String> findCadenceDates(
            Connection connection,
            String userId,
            String monthStart,
            String monthEnd) throws SQLException {
        try (var statement = connection.prepareStatement("""
                select date
                from daily_cadences
                where user_id = ? and date >= ? and date <= ?
                order by date
                """)) {
            statement.setString(1, userId);
            statement.setString(2, monthStart);
            statement.setString(3, monthEnd);
            try (var rows = statement.executeQuery()) {
                Set<String> result = new HashSet<>();
                while (rows.next()) {
                    result.add(rows.getString("date"));
                }
                return Set.copyOf(result);
            }
        }
    }

    public record CalendarMonthRows(List<TaskDayCounts> taskCounts, Set<String> cadenceDates) {
    }

    public record TaskDayCounts(
            String date,
            int taskCount,
            int completedTaskCount,
            int openTaskCount) {
    }
}
