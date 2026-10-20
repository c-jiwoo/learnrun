package com.learnrun.shared.sync;

import java.time.Instant;
import java.util.UUID;

public record ChangeEntry(
    long changeSeq, ChangeEntityType entityType, UUID entityId, long revision, Instant createdAt) {}
