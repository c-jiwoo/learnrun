package com.learnrun.feedback.application;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FeedbackResultRepository extends JpaRepository<FeedbackResultEntity, UUID> {}
