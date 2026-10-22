package com.learnrun.feedback.application;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.lang.Nullable;

/**
 * {@code feedback_requests} 행(V24, data-model 1절). 서버 운영 기록이며 앱으로 보내지 않는다. runId당 하나이고, 입력 요약·검사
 * 상세·응답 원문은 보관 기간이 지나거나 동의를 철회하면 지운다. 상태 전이는 worker가 한다.
 */
@Entity
@Table(name = "feedback_requests")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FeedbackRequestEntity {
  @Id private UUID id;

  @Column(name = "run_id", nullable = false, updatable = false)
  private UUID runId;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private FeedbackStatus status;

  @Nullable
  @Column(name = "consent_id")
  private UUID consentId;

  @Nullable
  @Column(name = "consent_text_version")
  private String consentTextVersion;

  /** research R3 허용 필드만 담은 FeedbackInput JSON. */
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

  public FeedbackRequestEntity(
      UUID id,
      UUID runId,
      UUID userId,
      FeedbackStatus status,
      Versions versions,
      String providerName,
      Instant createdAt) {
    this.id = id;
    this.runId = runId;
    this.userId = userId;
    this.status = status;
    this.promptVersion = versions.prompt();
    this.inputItemsVersion = versions.inputItems();
    this.validatorVersion = versions.validator();
    this.coachRulesVersion = versions.coachRules();
    this.providerName = providerName;
    this.createdAt = createdAt;
    if (status.isFinal()) {
      this.completedAt = createdAt;
    }
  }

  /** 입력 요약·검사 상세·응답 원문을 지운다. 상태·버전·지연은 통계용으로 남긴다(research R12). 이미 지웠으면 그대로 둔다. */
  public void purge(PurgeReason reason, Instant at) {
    if (purgedAt != null) {
      return;
    }
    inputSummary = null;
    validation = null;
    rawResponse = null;
    purgedAt = at;
    purgeReason = reason;
  }

  /**
   * 생성 당시 판정 기준 버전(FR-021).
   *
   * @param prompt 예: feedback-v1
   * @param inputItems 예: input-items-v1
   */
  public record Versions(String prompt, String inputItems, String validator, String coachRules) {}
}
