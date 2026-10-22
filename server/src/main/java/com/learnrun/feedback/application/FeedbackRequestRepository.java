package com.learnrun.feedback.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackRequestRepository extends JpaRepository<FeedbackRequestEntity, UUID> {
  Optional<FeedbackRequestEntity> findByRunId(UUID runId);
}
