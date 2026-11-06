package com.learnrun.feedback.weekly.summary;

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

  /** 워치를 찬 run(휴대폰+워치·워치만). 심박 경향은 이 run만 쓴다(FR-019). */
  public boolean watch() {
    return mode != RunMode.PHONE;
  }

  /** 008 피로 신호가 하나라도 있었는지. */
  public boolean fatigue() {
    return tracking.fatigueSignals() != null && !tracking.fatigueSignals().isEmpty();
  }

  /**
   * 짚어보기에 쓰는 판정(FR-017). 결과 화면(009)·기록 탭(011 {@code RecordVerdictRule})과 같은 기준이다. 기록 도전은 004 판정
   * 상태({@code runs.judgement_status}), 기록 유지는 009 {@code report.passed}를 쓴다. 기록 유지 run의 004 판정 상태는
   * 늘 {@code NOT_APPLICABLE}이라 그것만 보면 기록 유지 run이 후보에서 빠진다. 측정, 판정 없이 보관한 짧은 run({@code
   * report.passed}가 null), 판정 대기 중인 기록 도전은 null이다.
   *
   * @return {@code PASSED}·{@code FAILED} 또는 null
   */
  @Nullable
  public JudgementStatus verdict() {
    return switch (kind) {
      case ASSESSMENT -> null;
      case CHALLENGE ->
          judgementStatus == JudgementStatus.PASSED || judgementStatus == JudgementStatus.FAILED
              ? judgementStatus
              : null;
      case MAINTENANCE -> {
        Boolean passed = report == null ? null : report.passed();
        if (passed == null) {
          yield null;
        }
        yield passed ? JudgementStatus.PASSED : JudgementStatus.FAILED;
      }
    };
  }

  /** 짚어보기 비교 값. 009 범위 안 시간 비율이다. 없으면 null이다. */
  @Nullable
  public Double comparisonValue() {
    return report == null ? null : report.inRangeTimeRatio();
  }
}
