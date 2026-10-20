package com.learnrun.profile;

import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record UserView(
    UUID id,
    String provider,
    String nickname,
    Instant createdAt,
    @Nullable Instant deletionRequestedAt,
    String status) {}
