package com.learnrun.onboarding;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.model.Axis;
import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * openapi OnboardingProgress(Fields + userId·revision·updatedAt). MutationLedger가 저장한 응답을 다시 읽으므로
 * 필드를 평평하게 둔다. 지운 맞춤 질문 답 runAnswerChoice는 계약에 읽기용(deprecated)으로 남아 있어 항상 null로 내보내고, 저장한 응답을 다시 읽을
 * 때는 버린다.
 */
@JsonIgnoreProperties(value = "runAnswerChoice", allowGetters = true)
public record OnboardingProgressView(
    UUID userId,
    long revision,
    Instant updatedAt,
    @Nullable OnboardingStep lastSavedStep,
    Instant startedAt,
    @Nullable Instant lastSavedAt,
    @Nullable Instant completedAt,
    @Nullable Axis recommendedAxis,
    @Nullable Boolean axisKeptDefault,
    @Nullable Integer recommendedWeeklyFrequency,
    @Nullable Boolean weeklyFrequencyKeptDefault,
    @Nullable ReminderOutcome reminderOutcome) {

  /** 구버전 앱 호환용 고정값. 이미 배포된 앱은 응답의 이 필드를 필수로 읽는다. */
  @Nullable
  @JsonProperty("runAnswerChoice")
  public String runAnswerChoice() {
    return null;
  }

  static OnboardingProgressView of(OnboardingProgressEntity entity) {
    return new OnboardingProgressView(
        entity.getUserId(),
        entity.getRevision(),
        entity.getUpdatedAt(),
        entity.getLastSavedStep(),
        entity.getStartedAt(),
        entity.getLastSavedAt(),
        entity.getCompletedAt(),
        entity.getRecommendedAxis(),
        entity.getAxisKeptDefault(),
        entity.getRecommendedWeeklyFrequency(),
        entity.getWeeklyFrequencyKeptDefault(),
        entity.getReminderOutcome());
  }
}
