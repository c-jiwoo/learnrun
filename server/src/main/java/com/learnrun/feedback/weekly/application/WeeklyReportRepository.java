package com.learnrun.feedback.weekly.application;

import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WeeklyReportRepository
    extends JpaRepository<WeeklyReportEntity, WeeklyReportEntity.Key> {
  default Optional<WeeklyReportEntity> find(UUID userId, LocalDate weekStart) {
    return findById(new WeeklyReportEntity.Key(userId, weekStart));
  }
}
