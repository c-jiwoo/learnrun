package com.learnrun.onboarding;

import com.learnrun.shared.model.Axis;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.lang.Nullable;

/** {@code onboarding_progress} 행(V21). 사용자 1:1이고 revision은 저장할 때마다 1씩 오른다. */
@Entity
@Table(name = "onboarding_progress")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OnboardingProgressEntity {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  @Nullable
  @Enumerated(EnumType.STRING)
  @Column(name = "last_saved_step")
  private OnboardingStep lastSavedStep;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Nullable
  @Column(name = "last_saved_at")
  private Instant lastSavedAt;

  @Nullable
  @Column(name = "completed_at")
  private Instant completedAt;

  @Nullable
  @Enumerated(EnumType.STRING)
  @Column(name = "run_answer_choice")
  private RunAnswerChoice runAnswerChoice;

  @Nullable
  @Enumerated(EnumType.STRING)
  @Column(name = "recommended_axis")
  private Axis recommendedAxis;

  @Nullable
  @Column(name = "axis_kept_default")
  private Boolean axisKeptDefault;

  @Nullable
  @Column(name = "recommended_weekly_frequency")
  private Integer recommendedWeeklyFrequency;

  @Nullable
  @Column(name = "weekly_frequency_kept_default")
  private Boolean weeklyFrequencyKeptDefault;

  @Nullable
  @Enumerated(EnumType.STRING)
  @Column(name = "reminder_outcome")
  private ReminderOutcome reminderOutcome;

  @Column(nullable = false)
  private long revision;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public OnboardingProgressEntity(UUID userId, Instant startedAt, Instant updatedAt) {
    this.userId = userId;
    this.startedAt = startedAt;
    this.updatedAt = updatedAt;
  }

  public boolean isCompleted() {
    return completedAt != null;
  }
}
