package com.cadence.api.security;

public record CreatedSession(String token, String expiresAt) {

    @Override
    public String toString() {
        return "CreatedSession[token=[REDACTED], expiresAt=" + expiresAt + "]";
    }
}
