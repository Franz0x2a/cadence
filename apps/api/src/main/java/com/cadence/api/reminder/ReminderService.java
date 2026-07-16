package com.cadence.api.reminder;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;

import com.cadence.api.common.IdGenerator;
import com.cadence.api.reminder.Notifier.NotificationMessage;
import com.cadence.api.reminder.ReminderRepository.ReminderCandidate;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ReminderService {

    private static final int MAX_ATTEMPTS = 3;
    private static final Duration CLAIM_LEASE = Duration.ofMinutes(10);
    private static final int MAX_ERROR_LENGTH = 4000;
    private static final DateTimeFormatter ISO_MILLIS = new DateTimeFormatterBuilder()
            .appendInstant(3)
            .toFormatter();

    private final ReminderRepository repository;
    private final IdGenerator ids;
    private final Clock clock;

    @Inject
    public ReminderService(ReminderRepository repository) {
        this(repository, new IdGenerator(), Clock.systemUTC());
    }

    ReminderService(ReminderRepository repository, IdGenerator ids) {
        this(repository, ids, Clock.systemUTC());
    }

    ReminderService(ReminderRepository repository, IdGenerator ids, Clock clock) {
        this.repository = repository;
        this.ids = ids;
        this.clock = clock;
    }

    public void scan(Notifier notifier) {
        scan(notifier, clock.instant());
    }

    void scan(Notifier notifier, Instant scanTime) {
        String now = format(scanTime);
        String leaseCutoff = format(scanTime.minus(CLAIM_LEASE));
        for (ReminderCandidate candidate : repository.findDue(now)) {
            if (!shouldAttempt(candidate)) {
                continue;
            }

            String deliveryId;
            try {
                deliveryId = repository.claim(
                        candidate,
                        ids.create("delivery"),
                        now,
                        leaseCutoff).orElse(null);
            } catch (RuntimeException error) {
                continue;
            }
            if (deliveryId == null) {
                continue;
            }

            try {
                notifier.send(new NotificationMessage(candidate.title(), candidate.notes() == null ? "" : candidate.notes()));
            } catch (RuntimeException error) {
                try {
                    repository.markFailed(deliveryId, errorMessage(error));
                } catch (RuntimeException ignored) {
                    // The pending claim remains lease-protected and later rows must still run.
                }
                continue;
            }

            try {
                repository.markSent(deliveryId, now);
            } catch (RuntimeException ignored) {
                // The send already happened; leave the pending claim for at-least-once retry after the lease.
            }
        }
    }

    private static boolean shouldAttempt(ReminderCandidate candidate) {
        if (!"open".equals(candidate.status()) || candidate.deletedAt() != null || candidate.reminderAt() == null) {
            return false;
        }
        if ("sent".equals(candidate.deliveryStatus())) {
            return false;
        }
        return candidate.attemptCount() == null || candidate.attemptCount() < MAX_ATTEMPTS;
    }

    private static String errorMessage(RuntimeException error) {
        String message = error.getMessage();
        if (message == null || message.isEmpty()) {
            message = error.getClass().getSimpleName();
        }
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }

    private static String format(Instant value) {
        return ISO_MILLIS.format(value.truncatedTo(ChronoUnit.MILLIS));
    }
}
