package com.learnrun.onboarding;

import com.learnrun.shared.model.Axis;
import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * openapi OnboardingProgress(Fields + userId·revision·updatedAt). MutationLedger가 저장한 응답을 다시 읽으므로
 * 필드를 평평하게 둔다.
 */
public record OnboardingProgressView(
    UUID userId,
    long revision,
    Instant updatedAt,
    @Nullable OnboardingStep lastSavedStep,
    Instant startedAt,
    @Nullable Instant lastSavedAt,
    @Nullable Instant completedAt,
    @Nullable RunAnswerChoice runAnswerChoice,
    @Nullable Axis recommendedAxis,
    @Nullable Boolean axisKeptDefault,
    @Nullable Integer recommendedWeeklyFrequency,
    @Nullable Boolean weeklyFrequencyKeptDefault,
    @Nullable ReminderOutcome reminderOutcome) {

  static OnboardingProgressView of(OnboardingProgressEntity entity) {
    return new OnboardingProgressView(
        entity.getUserId(),
        entity.getRevision(),
        entity.getUpdatedAt(),
        entity.getLastSavedStep(),
        entity.getStartedAt(),
        entity.getLastSavedAt(),
        entity.getCompletedAt(),
        entity.getRunAnswerChoice(),
        entity.getRecommendedAxis(),
        entity.getAxisKeptDefault(),
        entity.getRecommendedWeeklyFrequency(),
        entity.getWeeklyFrequencyKeptDefault(),
        entity.getReminderOutcome());
  }
}
