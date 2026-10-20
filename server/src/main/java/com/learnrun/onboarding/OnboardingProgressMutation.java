package com.learnrun.onboarding;

import java.util.UUID;

/** openapi OnboardingProgressMutation. */
public record OnboardingProgressMutation(
    UUID mutationId, Long baseRevision, OnboardingProgressFields progress) {}
