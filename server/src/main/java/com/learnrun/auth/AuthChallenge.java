package com.learnrun.auth;

import java.time.Instant;
import java.util.UUID;

public record AuthChallenge(UUID challengeId, String nonce, Instant expiresAt) {}
