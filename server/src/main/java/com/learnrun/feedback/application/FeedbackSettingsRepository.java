package com.learnrun.feedback.application;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackSettingsRepository extends JpaRepository<FeedbackSettingsEntity, Boolean> {
  /** V24가 넣은 단일 행. */
  default FeedbackSettingsEntity current() {
    return findById(FeedbackSettingsEntity.SINGLETON)
        .orElseThrow(() -> new IllegalStateException("feedback_settings 행이 없다(V24 seed 확인)"));
  }
}
