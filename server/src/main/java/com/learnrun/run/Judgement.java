package com.learnrun.run;

import java.time.Instant;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record Judgement(
    JudgementStatus status,
    @Nullable Instant finalizedAt,
    boolean promotionApplied,
    @Nullable Boolean stageRunRecognized) {}
