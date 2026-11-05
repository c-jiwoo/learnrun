package com.learnrun.feedback.weekly.summary;

import com.learnrun.run.IntervalSummary;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.Report;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunStart;
import com.learnrun.run.Tracking;
import com.learnrun.stage.RunKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * 주간 리포트 대상 run 하나(research R5). DB 행에서 읽은 시작 snapshot·기록·결과를 그대로 들고, 집계·짚어보기·입력 조립이 쓰는 값만 꺼내 준다.
 * 판정·완료 수는 다시 계산하지 않고 저장된 값을 쓴다(spec Assumptions).
 *
 * @param judgementStatus {@code runs.judgement_status}
 */
public record WeeklyRun(
    UUID runId,
    RunKind kind,
    RunMode mode,
    Instant startedAt,
    LocalDate localDate,
    JudgementStatus judgementStatus,
    RunStart start,
    Tracking tracking,
    @Nullable Report report) {

  public double distanceMeters() {
    return tracking.distanceMeters();
  }

  public long movingMs() {
    return tracking.movingMs();
  }

  public boolean assessment() {
    return kind == RunKind.ASSESSMENT;
  }

  public boolean interval() {
    return kind == RunKind.INTERVAL;
  }

  /** 워치를 찬 run(휴대폰+워치·워치만). 심박 경향은 이 run만 쓴다(FR-019). */
  public boolean watch() {
    return mode != RunMode.PHONE;
  }

  /** 008 피로 신호가 하나라도 있었는지. */
  public boolean fatigue() {
    return tracking.fatigueSignals() != null && !tracking.fatigueSignals().isEmpty();
  }

  /**
   * 짚어보기에 쓰는 판정(FR-017). 측정·판정 없이 보관한 run·판정할 수 없는 인터벌은 null이다.
   *
   * @return {@code PASSED}·{@code FAILED} 또는 null
   */
  @Nullable
  public JudgementStatus verdict() {
    if (assessment()) {
      return null;
    }
    if (judgementStatus != JudgementStatus.PASSED && judgementStatus != JudgementStatus.FAILED) {
      return null;
    }
    if (interval() && intervalFastAverageRatio() == null) {
      return null;
    }
    return judgementStatus;
  }

  /** 짚어보기 비교 값. 인터벌은 007 빠른 구간 평균 달성률, 그 밖은 009 범위 안 시간 비율이다. 없으면 null이다. */
  @Nullable
  public Double comparisonValue() {
    if (interval()) {
      return intervalFastAverageRatio();
    }
    return report == null ? null : report.inRangeTimeRatio();
  }

  /** 인터벌 run이고 판정할 수 있을 때만 빠른 구간 평균 달성률. */
  @Nullable
  public Double intervalFastAverageRatio() {
    IntervalSummary summary = tracking.intervalSummary();
    if (!interval() || summary == null || Boolean.FALSE.equals(summary.judgeable())) {
      return null;
    }
    return summary.fastAverageRatio();
  }
}
