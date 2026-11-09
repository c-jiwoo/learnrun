package com.learnrun.run;

import java.time.Instant;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * @param levelGuidance 1.6.0 선택 필드. 1.6.0 전 payload에는 키가 없고 null로 읽는다.
 */
@With
public record Recommendation(
    RecommendationKind kind,
    @Nullable String reason,
    @Nullable String userChoice,
    @Nullable Instant chosenAt,
    @Nullable LevelGuidance levelGuidance) {}
