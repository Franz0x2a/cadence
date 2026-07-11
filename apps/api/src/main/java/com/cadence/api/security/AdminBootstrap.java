package com.cadence.api.security;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jboss.logging.Logger;

import com.cadence.api.common.IdGenerator;
import com.cadence.api.config.CadenceConfig;

import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;

@ApplicationScoped
public class AdminBootstrap {

    private static final Logger LOG = Logger.getLogger(AdminBootstrap.class);
    private static final DateTimeFormatter ISO_MILLIS = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private static final Pattern EMAIL = Pattern.compile(
            "^(?!\\.)(?!.*\\.\\.)([A-Z0-9_'+\\-.]*)[A-Z0-9_+-]@([A-Z0-9][A-Z0-9-]*\\.)+[A-Z]{2,}$",
            Pattern.CASE_INSENSITIVE);

    private final CadenceConfig.Admin config;
    private final UserRepository users;
    private final PasswordService passwords;
    private final Clock clock;
    private final IdGenerator ids;

    @Inject
    public AdminBootstrap(CadenceConfig config, UserRepository users, PasswordService passwords) {
        this(config.admin(), users, passwords, Clock.systemUTC(), new IdGenerator());
    }

    AdminBootstrap(
            CadenceConfig.Admin config,
            UserRepository users,
            PasswordService passwords,
            Clock clock,
            IdGenerator ids) {
        this.config = config;
        this.users = users;
        this.passwords = passwords;
        this.clock = clock;
        this.ids = ids;
    }

    void onStart(@Observes StartupEvent ignored) {
        long userCount = users.countUsers();
        Optional<String> email = normalizedEmail();
        Optional<String> password = usablePassword();

        if (email.isEmpty() || password.isEmpty()) {
            if (userCount == 0) {
                LOG.warn("Administrator bootstrap skipped because credentials are missing or invalid");
            }
            return;
        }

        Optional<UserRecord> existing = users.findByNormalizedEmail(email.get());
        if (existing.isPresent()) {
            if (config.reset()) {
                users.updatePasswordHash(existing.get().id(), passwords.hash(password.get()), now());
                LOG.info("Administrator password reset applied");
            }
            return;
        }

        if (userCount > 0) {
            LOG.warn("Administrator bootstrap skipped because users already exist");
            return;
        }

        String now = now();
        users.insert(new UserRecord(
                ids.create("usr"),
                email.get(),
                passwords.hash(password.get()),
                "Administrator",
                "admin",
                now,
                now));
        LOG.info("Administrator account created");
    }

    private Optional<String> normalizedEmail() {
        return config.email()
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .filter(value -> EMAIL.matcher(value).matches());
    }

    private Optional<String> usablePassword() {
        return config.password().filter(value -> !value.trim().isEmpty());
    }

    private String now() {
        Instant value = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        return ISO_MILLIS.format(value);
    }
}
