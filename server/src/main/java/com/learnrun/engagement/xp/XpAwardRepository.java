package com.learnrun.engagement.xp;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface XpAwardRepository extends JpaRepository<XpAwardEntity, UUID> {
  Optional<XpAwardEntity> findByUserIdAndRunId(UUID userId, UUID runId);

  /** cursor 이후 행. changeSeq 오름차순으로 limit개. */
  @Query(
      value =
          "SELECT * FROM xp_awards WHERE user_id = :userId AND change_seq > :after ORDER BY change_seq LIMIT :limit",
      nativeQuery = true)
  List<XpAwardEntity> findChanges(
      @Param("userId") UUID userId, @Param("after") long after, @Param("limit") int limit);

  @Query(
      value = "SELECT COALESCE(SUM(amount), 0) FROM xp_awards WHERE user_id = :userId",
      nativeQuery = true)
  long totalOf(@Param("userId") UUID userId);

  @Query(value = "SELECT nextval('engagement_change_seq')", nativeQuery = true)
  long nextChangeSeq();
}
