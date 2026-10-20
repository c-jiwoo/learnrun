package com.learnrun.run;

import com.learnrun.shared.error.ErrorResponse;
import java.time.Instant;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record BatchItemResult(
    UUID mutationId,
    UUID entityId,
    BatchItemStatus status,
    @Nullable Long revision,
    @Nullable Long sectionRevision,
    @Nullable Instant updatedAt,
    @Nullable ErrorResponse error) {}
