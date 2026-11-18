package com.learnrun.run;

import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** openapi {@code Run}. */
public record RunView(
    UUID id,
    UUID userId,
    String contractVersion,
    RunStart start,
    @Nullable Tracking tracking,
    @Nullable Report report,
    @Nullable Judgement judgement,
    SectionRevisions sectionRevisions,
    long revision,
    Instant updatedAt,
    @Nullable Instant expiredAt) {}
