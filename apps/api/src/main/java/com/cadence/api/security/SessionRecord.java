package com.cadence.api.security;

record SessionRecord(String id, String userId, String tokenHash, String expiresAt, String createdAt) {
}
