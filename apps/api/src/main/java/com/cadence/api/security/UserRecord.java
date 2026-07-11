package com.cadence.api.security;

public record UserRecord(
        String id,
        String email,
        String passwordHash,
        String displayName,
        String role,
        String createdAt,
        String updatedAt) {

    @Override
    public String toString() {
        return "UserRecord[id=" + id
                + ", email=" + email
                + ", passwordHash=[REDACTED]"
                + ", displayName=" + displayName
                + ", role=" + role
                + ", createdAt=" + createdAt
                + ", updatedAt=" + updatedAt
                + "]";
    }
}
