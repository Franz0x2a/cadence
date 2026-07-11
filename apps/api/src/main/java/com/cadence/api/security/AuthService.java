package com.cadence.api.security;

import java.util.Locale;
import java.util.Optional;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class AuthService {

    // Keep unknown-user failures on the same PBKDF2 path as wrong passwords.
    private static final String DUMMY_PASSWORD_HASH =
            "pbkdf2$210000$AAAAAAAAAAAAAAAAAAAAAA==$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private final UserRepository users;
    private final PasswordService passwords;
    private final SessionService sessions;

    @Inject
    public AuthService(UserRepository users, PasswordService passwords, SessionService sessions) {
        this.users = users;
        this.passwords = passwords;
        this.sessions = sessions;
    }

    public Optional<LoginResult> login(String email, String password) {
        if (email == null || password == null) {
            return Optional.empty();
        }
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        Optional<UserRecord> user = users.findByNormalizedEmail(normalizedEmail);
        String passwordHash = user.map(UserRecord::passwordHash).orElse(DUMMY_PASSWORD_HASH);
        boolean passwordMatches = passwords.verify(password, passwordHash);
        if (user.isEmpty() || !passwordMatches) {
            return Optional.empty();
        }
        return Optional.of(new LoginResult(
                AuthUserDto.from(user.get()),
                sessions.create(user.get().id())));
    }

    public Optional<AuthUserDto> getUser(String userId) {
        return users.findById(userId).map(AuthUserDto::from);
    }
}
