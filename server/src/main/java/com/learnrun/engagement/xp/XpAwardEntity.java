package com.learnrun.engagement.xp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** {@code xp_awards} 행(V27, 012 data-model 1절). run당 한 행이고 확정 뒤 바뀌지 않는다. run을 지워도 남는다(FR-003). */
@Entity
@Table(name = "xp_awards")
@Getter
@Setter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class XpAwardEntity {
  @Id private UUID id;

  @Column(name = "user_id", nullable = false, updatable = false)
  private UUID userId;

  @Column(name = "run_id", nullable = false, updatable = false)
  private UUID runId;

  @Column(name = "run_kind", nullable = false)
  private String runKind;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false)
  private List<XpLine> lines = List.of();

  @Column(nullable = false)
  private int amount;

  @Column(name = "belonging_week", nullable = false)
  private LocalDate belongingWeek;

  @Column(name = "rule_version", nullable = false)
  private String ruleVersion;

  @Column(name = "earned_at", nullable = false)
  private Instant earnedAt;

  @Column(nullable = false)
  private long revision;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  /** 증분 조회 순번. 저장 전에 {@code engagement_change_seq}에서 받는다. */
  @Column(name = "change_seq", nullable = false)
  private long changeSeq;

  public XpAwardEntity(
      UUID id,
      UUID userId,
      UUID runId,
      String runKind,
      List<XpLine> lines,
      LocalDate belongingWeek,
      String ruleVersion,
      Instant earnedAt,
      long changeSeq) {
    this.id = id;
    this.userId = userId;
    this.runId = runId;
    this.runKind = runKind;
    this.lines = List.copyOf(lines);
    this.amount = lines.stream().mapToInt(XpLine::amount).sum();
    this.belongingWeek = belongingWeek;
    this.ruleVersion = ruleVersion;
    this.earnedAt = earnedAt;
    this.revision = 0;
    this.updatedAt = earnedAt;
    this.changeSeq = changeSeq;
  }

  /** 적립 내역 한 줄. reason은 contracts/openapi.yaml XpLine enum이다. */
  public record XpLine(String reason, int amount) {}
}
