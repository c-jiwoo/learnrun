package com.learnrun.consent;

import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * openapi ConsentRecord. withdrawnAt은 서버가 인정한 효력 시각, withdrawalObservedAt은 기기에서 철회한 시각이다(data-model
 * 14절).
 */
public record ConsentRecord(
    UUID id,
    ConsentKind kind,
    String textVersion,
    Instant agreedAt,
    @Nullable Instant withdrawnAt,
    @Nullable Instant withdrawalObservedAt,
    Instant serverReceivedAt) {}
