package com.learnrun.engagement.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.lang.Nullable;

/**
 * {@code notification_settings} 행(V26, 012 data-model 4절). 시간·요일은 001 user_profiles에 있다. 알림 기기는
 * 마지막으로 저장한 기기다(FR-026).
 */
@Entity
@Table(name = "notification_settings")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class NotificationSettingsEntity {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  @Column(nullable = false)
  private boolean enabled;

  @Nullable
  @Column(name = "notification_device_id")
  private UUID notificationDeviceId;

  @Nullable
  @Column(name = "last_sent_on")
  private LocalDate lastSentOn;

  @Column(nullable = false)
  private long revision;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public NotificationSettingsEntity(UUID userId, Instant updatedAt) {
    this.userId = userId;
    this.updatedAt = updatedAt;
  }
}
