package com.learnrun.feedback.weekly.summary;

import com.learnrun.run.CheckIn;
import com.learnrun.run.FatigueEvaluation;
import com.learnrun.run.FatigueSignal;
import com.learnrun.run.FatigueSignalKind;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.Report;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.Tracking;
import com.learnrun.stage.RunKind;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * 주간 리포트 계산 테스트가 쓰는 대상 run. 기본은 2026-10-19 주 월요일 07:00(서울) 시작 기록 유지 통과 run이다. {@link #status}는 결과
 * 화면 판정(통과·실패·판정 없음)이고, 기록 도전이면 004 판정 상태로, 기록 유지면 009 {@code report.passed}로 저장한다.
 */
public final class WeeklyRunSamples {
  public static final LocalDate WEEK = LocalDate.parse("2026-10-19");
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  private RunKind kind = RunKind.MAINTENANCE;
  private RunMode mode = RunMode.PHONE;
  private JudgementStatus status = JudgementStatus.PASSED;
  private int day;
  private int hour = 7;
  private double distanceMeters = 4000;
  private long movingMs = 1_500_000;
  @Nullable private Double ratio = 0.8;
  private boolean fatigue;
  private boolean reportPresent = true;
  @Nullable private CheckIn checkIn;
  @Nullable private FatigueEvaluation heartRate;

  private WeeklyRunSamples() {}

  public static WeeklyRunSamples run() {
    return new WeeklyRunSamples();
  }

  public WeeklyRunSamples kind(RunKind value) {
    kind = value;
    return this;
  }

  public WeeklyRunSamples mode(RunMode value) {
    mode = value;
    return this;
  }

  public WeeklyRunSamples status(JudgementStatus value) {
    status = value;
    return this;
  }

  /** 월요일부터 며칠째(0~6). */
  public WeeklyRunSamples day(int value) {
    day = value;
    return this;
  }

  public WeeklyRunSamples hour(int value) {
    hour = value;
    return this;
  }

  public WeeklyRunSamples distance(double meters) {
    distanceMeters = meters;
    return this;
  }

  public WeeklyRunSamples moving(long ms) {
    movingMs = ms;
    return this;
  }

  /** 범위 안 시간 비율. 인터벌이면 빠른 구간 평균 달성률. */
  public WeeklyRunSamples ratio(@Nullable Double value) {
    ratio = value;
    return this;
  }

  public WeeklyRunSamples fatigue() {
    fatigue = true;
    return this;
  }

  /** 휴대폰+워치 run으로 바꾸고 008 심박 드리프트·과강도 시간을 남긴다. */
  public WeeklyRunSamples heartRate(double driftPercent, long overloadMs) {
    mode = RunMode.PHONE_WATCH;
    heartRate =
        RunSamples.fatigueEvaluation()
            .withDecouplingPct(driftPercent)
            .withOverloadTotalMs(overloadMs);
    return this;
  }

  /** 시작 전 체크인. */
  public WeeklyRunSamples checkIn(boolean pain, int fatigue, String... areas) {
    checkIn =
        new CheckIn(pain, null, fatigue, WEEK.atStartOfDay(SEOUL).toInstant(), List.of(areas));
    return this;
  }

  public WeeklyRunSamples noReport() {
    reportPresent = false;
    return this;
  }

  public WeeklyRun build() {
    LocalDate local = WEEK.plusDays(day);
    Instant startedAt = local.atTime(hour, 0).atZone(SEOUL).toInstant();
    RunStart start =
        RunSamples.start(kind, startedAt, checkIn, 65.0)
            .withMode(mode)
            .withSelectedStageNumber(kind == RunKind.ASSESSMENT ? null : 3);
    Tracking tracking =
        RunSamples.tracking()
            .withDistanceMeters(distanceMeters)
            .withMovingMs(movingMs)
            .withFatigueSignals(fatigue ? List.of(signal(startedAt)) : List.of())
            .withGapSplits(List.of(RunSamples.split(0), RunSamples.split(1)))
            .withFatigueEvaluation(heartRate);
    Report report =
        reportPresent ? RunSamples.report().withPassed(passed()).withInRangeTimeRatio(ratio) : null;
    // 실제 sync처럼 기록 도전만 004 판정 상태를 갖고, 기록 유지의 통과·실패는 009 report.passed에만 남는다.
    JudgementStatus stored = kind == RunKind.CHALLENGE ? status : JudgementStatus.NOT_APPLICABLE;
    return new WeeklyRun(
        UUID.randomUUID(), kind, mode, startedAt, local, stored, start, tracking, report);
  }

  // 판정(통과·실패)이 없는 run(측정·판정 없이 보관)은 report.passed가 null이다.
  @Nullable
  private Boolean passed() {
    if (kind == RunKind.ASSESSMENT) {
      return null;
    }
    return switch (status) {
      case PASSED -> true;
      case FAILED -> false;
      default -> null;
    };
  }

  private static FatigueSignal signal(Instant startedAt) {
    return new FatigueSignal(
        UUID.randomUUID(),
        FatigueSignalKind.FATIGUE,
        startedAt.plusSeconds(1200),
        null,
        List.of("PACE_DROP"),
        Map.of("paceDropPct", 9.0),
        false,
        true,
        "008-1");
  }
}
