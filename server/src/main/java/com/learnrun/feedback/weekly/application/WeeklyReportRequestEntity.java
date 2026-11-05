package com.learnrun.feedback.weekly.application;

import com.learnrun.feedback.application.PurgeReason;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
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
 * {@code weekly_report_requests} 행(V42, data-model 3절). 운영 기록이며 앱으로 보내지 않는다. 생성 회차({@code
 * generation} 0=처음, 1=다시 만들기)마다 하나다. 입력 요약·검사 상세·응답 원문은 보관 기간이 지나거나 동의를 철회하면 지운다(FR-034). 상태 전이는
 * worker가 JDBC로 하고 이 엔티티는 조회에만 쓴다.
 */
@Entity
@Table(name = "weekly_report_requests")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WeeklyReportRequestEntity {
  @Id private UUID id;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Column(name = "week_start", nullable = false, updatable = false)
  private LocalDate weekStart;

  @Column(nullable = false, updatable = false)
  private int generation;

  /** {@link WeeklyAiStatus}에서 {@code HIDDEN}을 뺀 값. */
  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private WeeklyAiStatus status;

  @Nullable
  @Column(name = "consent_id")
  private UUID consentId;

  @Nullable
  @Column(name = "consent_text_version")
  private String consentTextVersion;

  /** 허용 필드만 담은 {@code WeeklyReportInput} JSON. */
  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "input_summary")
  private String inputSummary;

  @Column(name = "prompt_version", nullable = false)
  private String promptVersion;

  @Column(name = "input_items_version", nullable = false)
  private String inputItemsVersion;

  @Column(name = "validator_version", nullable = false)
  private String validatorVersion;

  @Column(name = "coach_rules_version", nullable = false)
  private String coachRulesVersion;

  @Column(nullable = false)
  private int attempts;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Nullable
  @Column(name = "first_sent_at")
  private Instant firstSentAt;

  @Nullable
  @Column(name = "last_sent_at")
  private Instant lastSentAt;

  @Nullable
  @Column(name = "completed_at")
  private Instant completedAt;

  /** {@code max(만든 날 사용자 zone 09:00, 만든 시각 + attempt-window)}(research R10). */
  @Column(name = "deadline_at", nullable = false)
  private Instant deadlineAt;

  @Nullable
  @Column(name = "latency_ms")
  private Long latencyMs;

  @Nullable
  @Column(name = "lease_until")
  private Instant leaseUntil;

  @Nullable
  @Column(name = "next_attempt_at")
  private Instant nextAttemptAt;

  @Nullable
  @Column(name = "failure_reason")
  private String failureReason;

  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "validation")
  private String validation;

  /** provider 응답 원문. 로그에 남기지 않고 여기만 둔다. */
  @Nullable
  @Column(name = "raw_response")
  private String rawResponse;

  @Column(name = "provider_name", nullable = false)
  private String providerName;

  @Nullable
  @Column(name = "provider_model")
  private String providerModel;

  @Nullable
  @Column(name = "purged_at")
  private Instant purgedAt;

  @Nullable
  @Enumerated(EnumType.STRING)
  @Column(name = "purge_reason")
  private PurgeReason purgeReason;
}
