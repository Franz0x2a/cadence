package com.cadence.api.reminder;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.cadence.api.common.IdGenerator;
import com.cadence.api.db.Database;
import com.cadence.api.db.TestDatabaseCleaner;
import com.cadence.api.reminder.Notifier.NotificationMessage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import io.quarkus.scheduler.Scheduled;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

@QuarkusTest
class ReminderServiceTest {

    private static final String USER_ID = "usr_1";
    private static final String CREATED_AT = "2026-06-23T00:00:00.000Z";
    private static final Instant NOW = Instant.parse("2026-06-23T10:00:00.000Z");
    private static final DateTimeFormatter ISO_MILLIS = new DateTimeFormatterBuilder()
            .appendInstant(3)
            .toFormatter();
    private static final String DUE_AT = "2026-06-23T09:59:00.000Z";

    @Inject
    Database database;

    @Inject
    ReminderRepository repository;

    @Inject
    ObjectMapper objectMapper;

    @BeforeEach
    void setUp() throws Exception {
        TestDatabaseCleaner.clean(database);
        insertUser(USER_ID, "user1@example.com");
    }

    @AfterEach
    void tearDown() throws Exception {
        dropTrigger("fail_first_claim");
        dropTrigger("fail_first_failed_write");
        dropTrigger("fail_sent_write");
        TestDatabaseCleaner.clean(database);
    }

    @Test
    void scansOnlyDueOpenUndeletedTasks() throws Exception {
        insertTask("task_due", "Due", "Due notes", "open", DUE_AT, null);
        insertTask("task_exact", "Exact", null, "open", iso(NOW), null);
        insertTask("task_future", "Future", null, "open", "2026-06-23T10:00:00.001Z", null);
        insertTask("task_completed", "Completed", null, "completed", DUE_AT, null);
        insertTask("task_deleted", "Deleted", null, "open", DUE_AT, "2026-06-23T09:00:00.000Z");
        insertTask("task_without_reminder", "No reminder", null, "open", null, null);
        List<String> sentTitles = new ArrayList<>();

        service().scan(message -> sentTitles.add(message.title()), NOW);

        assertEquals(List.of("Due", "Exact"), sentTitles);
        assertEquals(1, deliveryCount("task_due"));
        assertEquals(1, deliveryCount("task_exact"));
        assertEquals(0, deliveryCount("task_future"));
        assertEquals(0, deliveryCount("task_completed"));
        assertEquals(0, deliveryCount("task_deleted"));
        assertEquals(0, deliveryCount("task_without_reminder"));
    }

    @Test
    void claimsBeforeSendingAndMarksSentOnlyAfterNotifierSucceeds() throws Exception {
        insertTask("task_1", "Water plants", "Kitchen first", "open", DUE_AT, null);
        List<String> events = new ArrayList<>();

        service().scan(message -> {
            DeliveryState pending = delivery("task_1");
            assertEquals("pending", pending.status());
            assertEquals(1, pending.attemptCount());
            assertNull(pending.sentAt());
            events.add("send");
            assertEquals(new NotificationMessage("Water plants", "Kitchen first"), message);
        }, NOW);

        DeliveryState sent = delivery("task_1");
        assertEquals(List.of("send"), events);
        assertTrue(sent.id().matches("^delivery_[0-9a-f]{32}$"));
        assertEquals("sent", sent.status());
        assertEquals(1, sent.attemptCount());
        assertNull(sent.lastError());
        assertEquals(iso(NOW), sent.sentAt());
        assertEquals(iso(NOW), sent.createdAt());
    }

    @Test
    void suppressesAlreadySentAndThreeAttemptDeliveries() throws Exception {
        insertTask("task_sent", "Sent", null, "open", DUE_AT, null);
        insertTask("task_max", "Max", null, "open", DUE_AT, null);
        insertDelivery("delivery_sent", "task_sent", DUE_AT, "sent", 1, CREATED_AT, iso(NOW));
        insertDelivery("delivery_max", "task_max", DUE_AT, "failed", 3, CREATED_AT, null);
        AtomicInteger sends = new AtomicInteger();

        service().scan(message -> sends.incrementAndGet(), NOW);

        assertEquals(0, sends.get());
        assertEquals("sent", delivery("task_sent").status());
        assertEquals(1, delivery("task_sent").attemptCount());
        assertEquals("failed", delivery("task_max").status());
        assertEquals(3, delivery("task_max").attemptCount());
    }

    @Test
    void freshPendingClaimIsSuppressedAndStalePendingClaimIsReclaimed() throws Exception {
        insertTask("task_fresh", "Fresh", null, "open", DUE_AT, null);
        insertTask("task_stale", "Stale", null, "open", DUE_AT, null);
        insertDelivery(
                "delivery_fresh", "task_fresh", DUE_AT, "pending", 1,
                "2026-06-23T09:55:00.000Z", null);
        insertDelivery(
                "delivery_stale", "task_stale", DUE_AT, "pending", 1,
                "2026-06-23T09:49:59.999Z", null);
        List<String> sentTitles = new ArrayList<>();

        service().scan(message -> sentTitles.add(message.title()), NOW);

        assertEquals(List.of("Stale"), sentTitles);
        DeliveryState fresh = delivery("task_fresh");
        assertEquals("pending", fresh.status());
        assertEquals(1, fresh.attemptCount());
        assertEquals("2026-06-23T09:55:00.000Z", fresh.createdAt());
        DeliveryState stale = delivery("task_stale");
        assertEquals("sent", stale.status());
        assertEquals(2, stale.attemptCount());
        assertEquals(iso(NOW), stale.createdAt());
        assertEquals(iso(NOW), stale.sentAt());
    }

    @Test
    void notifierFailureMarksFailedAndLaterRowsStillSend() throws Exception {
        insertTask("task_1", "First", null, "open", DUE_AT, null);
        insertTask("task_2", "Second", null, "open", DUE_AT, null);
        List<String> attempts = new ArrayList<>();

        service().scan(message -> {
            attempts.add(message.title());
            if (message.title().equals("First")) {
                throw new IllegalStateException("Telegram failed");
            }
        }, NOW);

        assertEquals(List.of("First", "Second"), attempts);
        DeliveryState first = delivery("task_1");
        assertEquals("failed", first.status());
        assertEquals("Telegram failed", first.lastError());
        assertNull(first.sentAt());
        DeliveryState second = delivery("task_2");
        assertEquals("sent", second.status());
        assertNull(second.lastError());
    }

    @Test
    void claimFailureDoesNotPreventLaterRowsFromSending() throws Exception {
        insertTask("task_1", "First", null, "open", DUE_AT, null);
        insertTask("task_2", "Second", null, "open", DUE_AT, null);
        createTrigger("""
                create trigger fail_first_claim
                before insert on reminder_deliveries
                when new.task_id = 'task_1'
                begin
                    select raise(abort, 'claim failed');
                end
                """);
        List<String> sentTitles = new ArrayList<>();

        service().scan(message -> sentTitles.add(message.title()), NOW);

        assertEquals(List.of("Second"), sentTitles);
        assertEquals(0, deliveryCount("task_1"));
        assertEquals("sent", delivery("task_2").status());
    }

    @Test
    void failedStatusWriteFailureLeavesPendingClaimAndLaterRowsStillSend() throws Exception {
        insertTask("task_1", "First", null, "open", DUE_AT, null);
        insertTask("task_2", "Second", null, "open", DUE_AT, null);
        createTrigger("""
                create trigger fail_first_failed_write
                before update on reminder_deliveries
                when new.task_id = 'task_1' and new.status = 'failed'
                begin
                    select raise(abort, 'failed status write failed');
                end
                """);
        List<String> attempts = new ArrayList<>();

        service().scan(message -> {
            attempts.add(message.title());
            if (message.title().equals("First")) {
                throw new IllegalStateException("send failed");
            }
        }, NOW);

        assertEquals(List.of("First", "Second"), attempts);
        DeliveryState first = delivery("task_1");
        assertEquals("pending", first.status());
        assertNull(first.lastError());
        assertEquals("sent", delivery("task_2").status());
    }

    @Test
    void sentStatusWriteFailureRetriesAtLeastOnceAfterTheLease() throws Exception {
        insertTask("task_1", "Retry", null, "open", DUE_AT, null);
        createTrigger("""
                create trigger fail_sent_write
                before update on reminder_deliveries
                when new.task_id = 'task_1' and new.status = 'sent'
                begin
                    select raise(abort, 'sent status write failed');
                end
                """);
        AtomicInteger sends = new AtomicInteger();
        Notifier notifier = message -> sends.incrementAndGet();

        service().scan(notifier, NOW);
        assertEquals(1, sends.get());
        assertEquals("pending", delivery("task_1").status());
        assertEquals(1, delivery("task_1").attemptCount());

        service().scan(notifier, NOW.plusSeconds(9 * 60));
        assertEquals(1, sends.get());
        assertEquals(1, delivery("task_1").attemptCount());

        dropTrigger("fail_sent_write");
        service().scan(notifier, NOW.plusSeconds(10 * 60).plusMillis(1));
        assertEquals(2, sends.get());
        DeliveryState retried = delivery("task_1");
        assertEquals("sent", retried.status());
        assertEquals(2, retried.attemptCount());
        assertEquals(iso(NOW.plusSeconds(10 * 60).plusMillis(1)), retried.sentAt());
    }

    @Test
    void telegramNotifierPostsExpectedJsonAndRedactsTokenFromFailures() throws Exception {
        AtomicReference<String> method = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
                0);
        server.createContext("/botsecret-token/sendMessage", exchange -> {
            method.set(exchange.getRequestMethod());
            path.set(exchange.getRequestURI().getPath());
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), UTF_8));
            byte[] response = "failure mentions secret-token".getBytes(UTF_8);
            exchange.sendResponseHeaders(500, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            URI baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            TelegramNotifier notifier = new TelegramNotifier(
                    "secret-token",
                    "chat-1",
                    HttpClient.newHttpClient(),
                    baseUri,
                    objectMapper);

            IllegalStateException error = assertThrows(IllegalStateException.class,
                    () -> notifier.send(new NotificationMessage("Title", "Body")));

            assertEquals("POST", method.get());
            assertEquals("/botsecret-token/sendMessage", path.get());
            JsonNode payload = objectMapper.readTree(requestBody.get());
            assertEquals("chat-1", payload.get("chat_id").textValue());
            assertEquals("Title\n\nBody", payload.get("text").textValue());
            assertTrue(payload.get("disable_web_page_preview").booleanValue());
            assertTrue(error.getMessage().contains("status 500"));
            assertTrue(error.getMessage().contains("[REDACTED]"));
            assertFalse(error.getMessage().contains("secret-token"));
            assertTrue(notifier.isConfigured());
            assertFalse(new TelegramNotifier("", "chat-1", HttpClient.newHttpClient(), baseUri, objectMapper)
                    .isConfigured());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void schedulerRunsEveryFiveMinutesSkipsConcurrencyAndHonorsEnablementAndConfiguration() throws Exception {
        var method = ReminderScheduler.class.getDeclaredMethod("runReminderScan");
        Scheduled scheduled = method.getAnnotation(Scheduled.class);
        assertNotNull(scheduled);
        assertEquals("5m", scheduled.every());
        assertEquals(Scheduled.ConcurrentExecution.SKIP, scheduled.concurrentExecution());

        AtomicInteger scans = new AtomicInteger();
        new ReminderScheduler(scans::incrementAndGet, () -> false, true).runReminderScan();
        new ReminderScheduler(scans::incrementAndGet, () -> true, false).runReminderScan();
        assertEquals(0, scans.get());

        new ReminderScheduler(scans::incrementAndGet, () -> true, true).runReminderScan();
        assertEquals(1, scans.get());
    }

    private ReminderService service() {
        return new ReminderService(repository, new IdGenerator());
    }

    private void insertUser(String id, String email) throws Exception {
        database.transaction(connection -> {
            execute(connection, """
                    insert into users (id, email, password_hash, display_name, role, created_at, updated_at)
                    values (?, ?, 'hash', 'User', 'admin', ?, ?)
                    """, id, email, CREATED_AT, CREATED_AT);
            return null;
        });
    }

    private void insertTask(
            String id,
            String title,
            String notes,
            String status,
            String reminderAt,
            String deletedAt) throws Exception {
        database.transaction(connection -> {
            execute(connection, """
                    insert into tasks (
                        id, user_id, title, notes, status, priority, reminder_at, sort_order,
                        created_at, updated_at, deleted_at
                    ) values (?, ?, ?, ?, ?, 'none', ?, 1000, ?, ?, ?)
                    """, id, USER_ID, title, notes, status, reminderAt, CREATED_AT, CREATED_AT, deletedAt);
            return null;
        });
    }

    private void insertDelivery(
            String id,
            String taskId,
            String reminderAt,
            String status,
            int attemptCount,
            String createdAt,
            String sentAt) throws Exception {
        database.transaction(connection -> {
            execute(connection, """
                    insert into reminder_deliveries (
                        id, user_id, task_id, reminder_at, channel, status, attempt_count,
                        last_error, sent_at, created_at
                    ) values (?, ?, ?, ?, 'telegram', ?, ?, null, ?, ?)
                    """, id, USER_ID, taskId, reminderAt, status, attemptCount, sentAt, createdAt);
            return null;
        });
    }

    private DeliveryState delivery(String taskId) {
        try {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("""
                        select id, status, attempt_count, last_error, sent_at, created_at
                        from reminder_deliveries
                        where task_id = ? and channel = 'telegram'
                        limit 1
                        """)) {
                    statement.setString(1, taskId);
                    try (var rows = statement.executeQuery()) {
                        assertTrue(rows.next(), "Expected delivery for " + taskId);
                        return new DeliveryState(
                                rows.getString("id"),
                                rows.getString("status"),
                                rows.getInt("attempt_count"),
                                rows.getString("last_error"),
                                rows.getString("sent_at"),
                                rows.getString("created_at"));
                    }
                }
            });
        } catch (SQLException error) {
            throw new IllegalStateException(error);
        }
    }

    private long deliveryCount(String taskId) throws Exception {
        return database.read(connection -> {
            try (var statement = connection.prepareStatement(
                    "select count(*) from reminder_deliveries where task_id = ?")) {
                statement.setString(1, taskId);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    return rows.getLong(1);
                }
            }
        });
    }

    private void createTrigger(String sql) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute(sql);
            }
            return null;
        });
    }

    private void dropTrigger(String name) throws Exception {
        database.transaction(connection -> {
            try (var statement = connection.createStatement()) {
                statement.execute("drop trigger if exists " + name);
            }
            return null;
        });
    }

    private static void execute(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < values.length; index++) {
                statement.setObject(index + 1, values[index]);
            }
            statement.executeUpdate();
        }
    }

    private static String iso(Instant value) {
        return ISO_MILLIS.format(value);
    }

    private record DeliveryState(
            String id,
            String status,
            int attemptCount,
            String lastError,
            String sentAt,
            String createdAt) {
    }
}
