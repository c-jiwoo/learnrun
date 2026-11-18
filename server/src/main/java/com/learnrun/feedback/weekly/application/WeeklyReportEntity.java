package com.learnrun.feedback.weekly.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.lang.Nullable;

/**
 * {@code weekly_reports} 행(V42, data-model 2절). 사용자에게 보이는 주간 리포트이고 사용자·소속 주마다 하나다(FR-012). 행 생성·상태
 * 전이는 {@code WeeklyReportService}·{@code WeeklyReportWorker}가 JDBC로 하고 이 엔티티는 조회에만 쓴다. {@code
 * included_run_ids}(uuid[])는 늦은 run 판정에만 쓰여 매핑하지 않는다.
 */
@Entity
@Table(name = "weekly_reports")
@IdClass(WeeklyReportEntity.Key.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WeeklyReportEntity {
  @Id
  @Column(name = "user_id")
  private UUID userId;

  /** 소속 주 월요일. */
  @Id
  @Column(name = "week_start")
  private LocalDate weekStart;

  @Column(name = "zone_id", nullable = false)
  private String zoneId;

  /** 서버가 계산한 {@code WeeklySummary} JSON. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false)
  private String summary;

  /** 짚어보기 카드 JSON 배열(0~2개). */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false)
  private String picks;

  @Enumerated(EnumType.STRING)
  @Column(name = "ai_status", nullable = false)
  private WeeklyAiStatus aiStatus;

  /** {@code {summary, picks:{best, worst}, trends, plan}}. {@code GENERATED}일 때만 있다. */
  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "ai_sections")
  private String aiSections;

  @Column(name = "aggregated_at", nullable = false)
  private Instant aggregatedAt;

  @Column(name = "first_generated_at", nullable = false)
  private Instant firstGeneratedAt;

  @Column(name = "regenerated_count", nullable = false)
  private int regeneratedCount;

  @Nullable
  @Column(name = "last_checked_on")
  private LocalDate lastCheckedOn;

  @Enumerated(EnumType.STRING)
  @Column(name = "notify_state", nullable = false)
  private WeeklyNotifyState notifyState;

  @Nullable
  @Column(name = "notified_at")
  private Instant notifiedAt;

  @Nullable
  @Column(name = "read_at")
  private Instant readAt;

  @Nullable
  @Column(name = "hidden_at")
  private Instant hiddenAt;

  @Column(nullable = false)
  private long revision;

  @Column(name = "change_seq", nullable = false)
  private long changeSeq;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** 복합 키. */
  public record Key(UUID userId, LocalDate weekStart) implements Serializable {}
}
