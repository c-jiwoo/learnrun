package com.learnrun.engagement.streak;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.lang.Nullable;

/**
 * {@code streak_weeks} 행(V26, 012 data-model 2절). success는 null·false에서 true로만, state는 OPEN →
 * EVALUATED → FINAL로만 바뀐다(research R3).
 */
@Entity
@Table(name = "streak_weeks")
@IdClass(StreakWeekEntity.Key.class)
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StreakWeekEntity {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  @Id
  @Column(name = "week_start")
  private LocalDate weekStart;

  @Column(name = "weekly_frequency", nullable = false)
  private int weeklyFrequency;

  @Column(name = "completed_count", nullable = false)
  private int completedCount;

  @Nullable private Boolean success;

  @Column(nullable = false)
  private String state;

  @Column(name = "zone_id", nullable = false)
  private String zoneId;

  @Column(name = "closes_at", nullable = false)
  private Instant closesAt;

  @Nullable
  @Column(name = "evaluated_at")
  private Instant evaluatedAt;

  @Column(nullable = false)
  private long revision;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "change_seq", nullable = false)
  private long changeSeq;

  public StreakWeekEntity(UUID userId, LocalDate weekStart) {
    this.userId = userId;
    this.weekStart = weekStart;
  }

  /** 복합 키. */
  public record Key(UUID userId, LocalDate weekStart) implements Serializable {}
}
