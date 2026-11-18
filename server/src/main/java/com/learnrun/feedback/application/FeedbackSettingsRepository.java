package com.learnrun.feedback.application;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface FeedbackSettingsRepository extends JpaRepository<FeedbackSettingsEntity, Boolean> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select settings from FeedbackSettingsEntity settings where settings.singleton = true")
  FeedbackSettingsEntity lockCurrent();

  /** V24가 넣은 단일 행. */
  default FeedbackSettingsEntity current() {
    return findById(FeedbackSettingsEntity.SINGLETON)
        .orElseThrow(() -> new IllegalStateException("feedback_settings 행이 없다(V24 seed 확인)"));
  }
}
