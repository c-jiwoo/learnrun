package com.learnrun.engagement.streak;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** {@code streak_best} 행(V26). 최고 연속 기록은 max로만 합친다(FR-008). */
@Entity
@Table(name = "streak_best")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StreakBestEntity {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  @Column(name = "best_streak", nullable = false)
  private int bestStreak;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public StreakBestEntity(UUID userId, int bestStreak, Instant updatedAt) {
    this.userId = userId;
    this.bestStreak = bestStreak;
    this.updatedAt = updatedAt;
  }
}
