package com.learnrun.weight;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record WeightRecord(
    UUID id,
    Instant measuredAt,
    String zoneId,
    LocalDate localDate,
    BigDecimal weightKg,
    String source,
    String entryPoint,
    @Nullable String externalRecordId,
    UUID userId,
    Instant createdAt,
    long revision,
    Instant updatedAt) {}
