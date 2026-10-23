package com.learnrun.engagement.notification;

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

/** {@code reminder_logs} 행(V26, 012 data-model 6절). append-only이고 같은 PK 재전송은 무시한다. */
@Entity
@Table(name = "reminder_logs")
@IdClass(ReminderLogEntity.Key.class)
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReminderLogEntity {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  @Id
  @Column(name = "device_id")
  private UUID deviceId;

  @Id
  @Column(name = "local_date")
  private LocalDate localDate;

  @Id
  @Column(name = "fired_at")
  private Instant firedAt;

  @Column(name = "scheduled_for", nullable = false)
  private Instant scheduledFor;

  @Nullable
  @Column(name = "posted_at")
  private Instant postedAt;

  @Column(nullable = false)
  private String outcome;

  @Nullable
  @Column(name = "run_kind_shown")
  private String runKindShown;

  @Column(name = "lookback_included", nullable = false)
  private boolean lookbackIncluded;

  @Column(nullable = false)
  private boolean exact;

  @Column(name = "received_at", nullable = false)
  private Instant receivedAt;

  public ReminderLogEntity(UUID userId, UUID deviceId, LocalDate localDate, Instant firedAt) {
    this.userId = userId;
    this.deviceId = deviceId;
    this.localDate = localDate;
    this.firedAt = firedAt;
  }

  /** 복합 키. */
  public record Key(UUID userId, UUID deviceId, LocalDate localDate, Instant firedAt)
      implements Serializable {}
}
