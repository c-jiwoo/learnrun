package com.learnrun.engagement.streak;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface StreakBestRepository extends JpaRepository<StreakBestEntity, UUID> {}
