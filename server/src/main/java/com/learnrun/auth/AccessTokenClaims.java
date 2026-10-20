package com.learnrun.auth;

import java.util.UUID;

public record AccessTokenClaims(UUID userId, UUID sessionId) {}
