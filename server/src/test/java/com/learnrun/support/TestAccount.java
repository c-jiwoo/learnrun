package com.learnrun.support;

import java.util.UUID;

public record TestAccount(UUID userId, UUID sessionId, String accessToken) {}
