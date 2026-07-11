package com.cadence.api.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class SessionService {

    private static final Duration SESSION_TTL = Duration.ofDays(30);
    private static final DateTimeFormatter ISO_MILLIS = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();

    private final SessionRepository repository;
    private final Clock clock;
    private final Supplier<UUID> uuidSupplier;

    @Inject
    public SessionService(SessionRepository repository) {
        this(repository, Clock.systemUTC(), UUID::randomUUID);
    }

    SessionService(SessionRepository repository, Clock clock, Supplier<UUID> uuidSupplier) {
        this.repository = repository;
        this.clock = clock;
        this.uuidSupplier = uuidSupplier;
    }

    public CreatedSession create(String userId) {
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        String token = uuidSupplier.get().toString();
        String id = "ses_" + uuidSupplier.get().toString().replace("-", "");
        String createdAt = format(now);
        String expiresAt = format(now.plus(SESSION_TTL));
        repository.insert(new SessionRecord(id, userId, hashToken(token), expiresAt, createdAt));
        return new CreatedSession(token, expiresAt);
    }

    public Optional<String> findUserId(String token) {
        if (token == null || token.isEmpty()) {
            return Optional.empty();
        }
        String now = format(clock.instant().truncatedTo(ChronoUnit.MILLIS));
        return repository.findValidUserId(hashToken(token), now);
    }

    public void delete(String token) {
        if (token != null && !token.isEmpty()) {
            repository.deleteByTokenHash(hashToken(token));
        }
    }

    private static String format(Instant value) {
        return ISO_MILLIS.format(value);
    }

    private static String hashToken(String token) {
        byte[] bytes = token.getBytes(StandardCharsets.UTF_8);
        byte[] digest = null;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable", error);
        } finally {
            Arrays.fill(bytes, (byte) 0);
            if (digest != null) {
                Arrays.fill(digest, (byte) 0);
            }
        }
    }
}
