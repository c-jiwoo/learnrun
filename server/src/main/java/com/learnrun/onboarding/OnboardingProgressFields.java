package com.learnrun.onboarding;

import com.learnrun.shared.model.Axis;
import java.time.Instant;
import org.springframework.lang.Nullable;

/** openapi OnboardingProgressFields. 클라이언트가 보내는 진행 상태 값이다. */
public record OnboardingProgressFields(
    @Nullable OnboardingStep lastSavedStep,
    Instant startedAt,
    @Nullable Instant lastSavedAt,
    @Nullable Instant completedAt,
    @Nullable RunAnswerChoice runAnswerChoice,
    @Nullable Axis recommendedAxis,
    @Nullable Boolean axisKeptDefault,
    @Nullable Integer recommendedWeeklyFrequency,
    @Nullable Boolean weeklyFrequencyKeptDefault,
    @Nullable ReminderOutcome reminderOutcome) {}
