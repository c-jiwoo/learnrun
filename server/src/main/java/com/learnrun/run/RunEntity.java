package com.learnrun.run;

import com.learnrun.shared.event.RunSection;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.lang.Nullable;

/**
 * {@code runs} 행(V2·V4·V20·V28). 조회 키·상태는 열, 영역 값은 {@link RunPayloadValidator}를 통과한 JSONB 문자열이다.
 * completed·ended_at·judgement_status는 JSONB에서 뽑은 조회용 사본이라 영역을 쓸 때 함께 맞춘다.
 */
@Entity
@Table(name = "runs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RunEntity {
  @Id private UUID id;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Setter
  @Column(name = "contract_version", nullable = false)
  private String contractVersion;

  @Column(nullable = false, updatable = false)
  private String kind;

  @Column(nullable = false, updatable = false)
  private String mode;

  @Column(name = "started_at", nullable = false, updatable = false)
  private Instant startedAt;

  @Column(name = "zone_id", nullable = false, updatable = false)
  private String zoneId;

  @Column(name = "local_date", nullable = false, updatable = false)
  private LocalDate localDate;

  @Column(name = "belonging_week", nullable = false, updatable = false)
  private LocalDate belongingWeek;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "start_snapshot", nullable = false, updatable = false)
  private String startSnapshot;

  @Setter
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Setter
  @Column(name = "judgement_status", nullable = false)
  private String judgementStatus = JudgementStatus.PENDING.name();

  @Setter
  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  private String tracking;

  @Setter
  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  private String report;

  @Setter
  @Nullable
  @JdbcTypeCode(SqlTypes.JSON)
  private String judgement;

  @Setter
  @Column(name = "start_revision", nullable = false)
  private long startRevision;

  @Setter
  @Column(name = "tracking_revision", nullable = false)
  private long trackingRevision;

  @Setter
  @Column(name = "report_revision", nullable = false)
  private long reportRevision;

  @Setter
  @Column(name = "judgement_revision", nullable = false)
  private long judgementRevision;

  @Setter
  @Column(nullable = false)
  private long revision;

  @Setter @Nullable private Boolean completed;

  @Setter
  @Nullable
  @Column(name = "ended_at")
  private Instant endedAt;

  // 시작 뒤 24시간 넘게 종료되지 않아 RunExpiryJob이 만료로 표시한 시각(V28). 종료 tracking을 받으면 비운다.
  @Setter
  @Nullable
  @Column(name = "expired_at")
  private Instant expiredAt;

  // 종료 뒤 적용한 tracking 보충 묶음(SupplementGroup 이름).
  @Setter
  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "supplemented_groups", nullable = false)
  private String[] supplementedGroups = new String[0];

  public RunEntity(
      UUID id,
      UUID userId,
      String contractVersion,
      String kind,
      String mode,
      Instant startedAt,
      String zoneId,
      LocalDate localDate,
      LocalDate belongingWeek,
      String startSnapshot,
      Instant updatedAt) {
    this.id = id;
    this.userId = userId;
    this.contractVersion = contractVersion;
    this.kind = kind;
    this.mode = mode;
    this.startedAt = startedAt;
    this.zoneId = zoneId;
    this.localDate = localDate;
    this.belongingWeek = belongingWeek;
    this.startSnapshot = startSnapshot;
    this.updatedAt = updatedAt;
  }

  public long sectionRevision(RunSection section) {
    return switch (section) {
      case START -> startRevision;
      case TRACKING -> trackingRevision;
      case REPORT -> reportRevision;
      case JUDGEMENT -> judgementRevision;
    };
  }
}
