package com.cadence.api.security;

public record LoginResult(AuthUserDto user, CreatedSession session) {
}
