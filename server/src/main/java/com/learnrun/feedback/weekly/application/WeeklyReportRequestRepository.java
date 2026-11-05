package com.learnrun.feedback.weekly.application;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WeeklyReportRequestRepository
    extends JpaRepository<WeeklyReportRequestEntity, UUID> {
  List<WeeklyReportRequestEntity> findByUserIdAndWeekStartOrderByGeneration(
      UUID userId, LocalDate weekStart);
}
