package com.learnrun.feedback.application;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.lang.Nullable;

/**
 * {@code feedback_results} 행(V24·V42, 010 data-model 2절·018 data-model 1절). 앱에 보이는 상태와 문장이며 run과
 * 수명이 같다. {@code GENERATED → HIDDEN}만 결과 쪽에서 더 일어난다.
 */
@Entity
@Table(name = "feedback_results")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FeedbackResultEntity {
  @Id
  @Column(name = "run_id")
  private UUID runId;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private FeedbackStatus status;

  /** 문장형(SENTENCES_V1)이고 GENERATED·HIDDEN이면 1~2개, 그 외 빈 목록. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false)
  private List<String> sentences = List.of();

  /** V42 기본값은 SENTENCES_V1이다. 018 이전 결과는 모두 문장형으로 남는다. */
  @Enumerated(EnumType.STRING)
  @Column(name = "format_version", nullable = false)
  private FeedbackFormatVersion formatVersion = FeedbackFormatVersion.SENTENCES_V1;

  /** 세 칸(SECTIONS_V1)이고 GENERATED일 때만 있다. 감추면 비운다. */
  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "sections")
  private ReportSections sections;

  /** 결과 화면 추천에 붙는 AI 이유(018 US7). GENERATED 결과이고 이유 검사를 통과했을 때만 있다. */
  @Nullable
  @Column(name = "recommendation_reason")
  private String recommendationReason;

  /** GENERATED | REJECTED | HIDDEN. report-v2로 만든 기록 도전·기록 유지 추천 결과에서만 값이 있다. */
  @Nullable
  @Column(name = "recommendation_reason_status")
  private String recommendationReasonStatus;

  /** 이유를 만들 때 본 추천. */
  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "recommendation_basis")
  private RecommendationReasonResult.Basis recommendationBasis;

  /** 첫 측정 배치 요약(018 US8)이면 true. 세 칸 뜻이 "측정 결과 / 이렇게 정했어요 / 1단계는"이다. */
  @Column(name = "placement", nullable = false)
  private boolean placement;

  /** 보조 지표. 서버 생성 지연이 15초 이내였는지. 결과 화면 표시는 앱이 결과 화면 진입 시각으로 판단한다(research R7). */
  @Column(name = "display_on_result", nullable = false)
  private boolean displayOnResult;

  @Nullable
  @Column(name = "requested_at")
  private Instant requestedAt;

  @Nullable
  @Column(name = "generated_at")
  private Instant generatedAt;

  @Nullable
  @Column(name = "hidden_at")
  private Instant hiddenAt;

  @Column(nullable = false)
  private long revision;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "change_seq", nullable = false)
  private long changeSeq;

  public FeedbackResultEntity(
      UUID runId, UUID userId, FeedbackStatus status, Instant updatedAt, long changeSeq) {
    this.runId = runId;
    this.userId = userId;
    this.status = status;
    this.updatedAt = updatedAt;
    this.changeSeq = changeSeq;
  }
}
