package com.cadence.api.reminder;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.cadence.api.db.Database;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ReminderRepository {

    private static final String CHANNEL = "telegram";
    private static final int MAX_ATTEMPTS = 3;

    private final Database database;

    @Inject
    public ReminderRepository(Database database) {
        this.database = database;
    }

    public List<ReminderCandidate> findDue(String now) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("""
                        select t.id, t.user_id, t.title, t.notes, t.status, t.reminder_at, t.deleted_at,
                               d.id as delivery_id, d.status as delivery_status,
                               d.attempt_count, d.created_at as delivery_created_at
                        from tasks t
                        left join reminder_deliveries d
                          on d.task_id = t.id
                         and d.reminder_at = t.reminder_at
                         and d.channel = ?
                        where t.reminder_at is not null
                          and t.reminder_at <= ?
                        order by t.reminder_at, t.id
                        """)) {
                    statement.setString(1, CHANNEL);
                    statement.setString(2, now);
                    try (var rows = statement.executeQuery()) {
                        List<ReminderCandidate> result = new ArrayList<>();
                        while (rows.next()) {
                            result.add(map(rows));
                        }
                        return List.copyOf(result);
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("query due reminders", error);
        }
    }

    public Optional<String> claim(
            ReminderCandidate candidate,
            String deliveryId,
            String now,
            String leaseCutoff) {
        try {
            return database.immediateTransaction(connection -> {
                try (var statement = connection.prepareStatement("""
                        insert into reminder_deliveries (
                            id, user_id, task_id, reminder_at, channel, status,
                            attempt_count, last_error, sent_at, created_at
                        ) values (?, ?, ?, ?, ?, 'pending', 1, null, null, ?)
                        on conflict(task_id, reminder_at, channel) do update set
                            status = excluded.status,
                            attempt_count = reminder_deliveries.attempt_count + 1,
                            last_error = null,
                            sent_at = null,
                            created_at = excluded.created_at
                        where reminder_deliveries.status != 'sent'
                          and (reminder_deliveries.status != 'pending' or reminder_deliveries.created_at < ?)
                          and reminder_deliveries.attempt_count < ?
                        returning id
                        """)) {
                    statement.setString(1, deliveryId);
                    statement.setString(2, candidate.userId());
                    statement.setString(3, candidate.taskId());
                    statement.setString(4, candidate.reminderAt());
                    statement.setString(5, CHANNEL);
                    statement.setString(6, now);
                    statement.setString(7, leaseCutoff);
                    statement.setInt(8, MAX_ATTEMPTS);
                    try (var rows = statement.executeQuery()) {
                        return rows.next() ? Optional.of(rows.getString("id")) : Optional.empty();
                    }
                }
            });
        } catch (SQLException error) {
            throw failure("claim reminder delivery", error);
        }
    }

    public void markSent(String deliveryId, String now) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement("""
                        update reminder_deliveries
                        set status = 'sent', last_error = null, sent_at = ?
                        where id = ?
                        """)) {
                    statement.setString(1, now);
                    statement.setString(2, deliveryId);
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("mark reminder sent", error);
        }
    }

    public void markFailed(String deliveryId, String message) {
        try {
            database.transaction(connection -> {
                try (var statement = connection.prepareStatement("""
                        update reminder_deliveries
                        set status = 'failed', last_error = ?, sent_at = null
                        where id = ?
                        """)) {
                    statement.setString(1, message);
                    statement.setString(2, deliveryId);
                    statement.executeUpdate();
                }
                return null;
            });
        } catch (SQLException error) {
            throw failure("mark reminder failed", error);
        }
    }

    private static ReminderCandidate map(ResultSet rows) throws SQLException {
        Integer attemptCount = rows.getObject("attempt_count") == null
                ? null
                : rows.getInt("attempt_count");
        return new ReminderCandidate(
                rows.getString("id"),
                rows.getString("user_id"),
                rows.getString("title"),
                rows.getString("notes"),
                rows.getString("status"),
                rows.getString("reminder_at"),
                rows.getString("deleted_at"),
                rows.getString("delivery_id"),
                rows.getString("delivery_status"),
                attemptCount,
                rows.getString("delivery_created_at"));
    }

    private static IllegalStateException failure(String action, SQLException error) {
        return new IllegalStateException("Failed to " + action, error);
    }

    public record ReminderCandidate(
            String taskId,
            String userId,
            String title,
            String notes,
            String status,
            String reminderAt,
            String deletedAt,
            String deliveryId,
            String deliveryStatus,
            Integer attemptCount,
            String deliveryCreatedAt) {
    }
}
