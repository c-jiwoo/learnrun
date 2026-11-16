package com.learnrun.onboarding;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.learnrun.shared.model.Axis;
import java.time.Instant;
import org.springframework.lang.Nullable;

/**
 * openapi OnboardingProgressFields. 클라이언트가 보내는 진행 상태 값이다. 지운 맞춤 질문 답 runAnswerChoice(deprecated)는
 * 구버전 앱이 보내도 받기만 하고 버린다.
 */
@JsonIgnoreProperties("runAnswerChoice")
public record OnboardingProgressFields(
    @Nullable OnboardingStep lastSavedStep,
    Instant startedAt,
    @Nullable Instant lastSavedAt,
    @Nullable Instant completedAt,
    @Nullable Axis recommendedAxis,
    @Nullable Boolean axisKeptDefault,
    @Nullable Integer recommendedWeeklyFrequency,
    @Nullable Boolean weeklyFrequencyKeptDefault,
    @Nullable ReminderOutcome reminderOutcome) {}
