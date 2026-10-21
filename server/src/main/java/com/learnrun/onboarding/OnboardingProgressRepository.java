package com.learnrun.onboarding;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OnboardingProgressRepository
    extends JpaRepository<OnboardingProgressEntity, UUID> {}
