package com.example.busbooking.identity.internal.security;

import java.time.Instant;

public record VerifiedToken(Long userId, Instant issuedAt, Instant expiresAt, int tokenVersion) { }
