package com.learnrun.engagement.streak;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StreakWeekRepository
    extends JpaRepository<StreakWeekEntity, StreakWeekEntity.Key> {
  @Query(
      value =
          "SELECT * FROM streak_weeks WHERE user_id = :userId AND change_seq > :after ORDER BY change_seq LIMIT :limit",
      nativeQuery = true)
  List<StreakWeekEntity> findChanges(
      @Param("userId") UUID userId, @Param("after") long after, @Param("limit") int limit);

  @Query(value = "SELECT nextval('engagement_change_seq')", nativeQuery = true)
  long nextChangeSeq();
}
