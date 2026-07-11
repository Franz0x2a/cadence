package com.cadence.api.security;

public record AuthUserDto(String id, String email, String displayName, String role) {

    static AuthUserDto from(UserRecord user) {
        return new AuthUserDto(user.id(), user.email(), user.displayName(), user.role());
    }
}
