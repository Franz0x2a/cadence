package com.cadence.api.reminder;

import java.util.function.BooleanSupplier;

import org.jboss.logging.Logger;

import com.cadence.api.config.CadenceConfig;

import io.quarkus.scheduler.Scheduled;
import io.quarkus.scheduler.Scheduled.ConcurrentExecution;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class ReminderScheduler {

    private static final Logger LOG = Logger.getLogger(ReminderScheduler.class);

    private final Runnable scanAction;
    private final BooleanSupplier configured;
    private final boolean enabled;

    @Inject
    public ReminderScheduler(
            ReminderService service,
            TelegramNotifier notifier,
            CadenceConfig config) {
        this(() -> service.scan(notifier), notifier::isConfigured, config.reminder().enabled());
    }

    ReminderScheduler(Runnable scanAction, BooleanSupplier configured, boolean enabled) {
        this.scanAction = scanAction;
        this.configured = configured;
        this.enabled = enabled;
    }

    @Scheduled(every = "5m", concurrentExecution = ConcurrentExecution.SKIP)
    void runReminderScan() {
        if (!enabled || !configured.getAsBoolean()) {
            return;
        }
        try {
            scanAction.run();
        } catch (RuntimeException error) {
            LOG.errorf("Reminder scan failed type=%s", error.getClass().getName());
        }
    }
}
