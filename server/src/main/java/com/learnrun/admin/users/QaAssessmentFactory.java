package com.learnrun.admin.users;

import com.learnrun.run.CalorieEstimate;
import com.learnrun.run.GoalSnapshot;
import com.learnrun.run.GoalSnapshotKind;
import com.learnrun.run.Judgement;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.PhonePosition;
import com.learnrun.run.Report;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunStart;
import com.learnrun.run.Tracking;
import com.learnrun.run.TrackingEndReason;
import com.learnrun.run.WeightSource;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.Journey;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.JourneyStartBasis;
import com.learnrun.stage.LadderBoundary;
import com.learnrun.stage.LadderChoice;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.LadderReservationStatus;
import com.learnrun.stage.MeasurementConfiguration;
import com.learnrun.stage.MeasurementEndReason;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import com.learnrun.stage.RunKind;
import com.learnrun.stage.StageState;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.ladder.StageLadderCreate.AppliedProfileGoal;
import com.learnrun.stage.rule.JourneyLadder;
import com.learnrun.stage.rule.StageIds;
import com.learnrun.stage.rule.StageRuleValidator;
import com.learnrun.stage.rule.StageRules;
import com.learnrun.stage.rule.Vdot;
import com.learnrun.stage.weekly.WeeklyRunGuideUpsert;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * QA용 러닝 기록 넣기에서 첫 측정을 마치지 않은 계정의 첫 측정과 첫 여정 값을 만든다(S15P31E104-632). 앱이 첫 측정 결과 화면에서 "시작"을 누를 때 올리는
 * 값(측정 run → 측정 결과·고르기 전 제안 → 사다리 → 제안 적용·스테이지·여정 → 첫 주 안내 → 프로필 최종 목표)을 앱 규칙(003
 * LadderRecommender·004 DefaultJourneyRules·StageRuleEngineImpl.createInitialLadder)과 같은 계산으로 만든다.
 * 서버는 이 값을 앱 업로드와 같은 동기화 서비스로 받아 검증한다.
 *
 * <p>측정은 편한 페이스로 쉬지 않고 달린 값이다. 페이스는 넣을 기록의 페이스를 쓰되 1단계가 걷기 기준(1km 8분 30초)보다 느려 버티기 여정이 되지 않도록 빠르게
 * 맞춘다. 여정 목표는 앱 기본값과 같다. 프로필 최종 목표에 30단계 안에 닿으면 그 값, 아니면 닿을 수 있는 가장 어려운 값을 쉬운 쪽 단위로 맞춘 값이다.
 */
final class QaAssessmentFactory {
  /** 측정 종료 목표가 없거나 멀면 이만큼 달리고 멈춘 것으로 둔다. */
  static final long MEASURE_MS = 20 * 60_000L;

  /** 003 MIN_MOVING_MS. 목표에 먼저 닿아도 이동 시간이 이만큼 차야 끝난다. */
  static final long MIN_MEASURE_MS = 10 * 60_000L;

  /** 003 SAFETY_LIMIT_MS. */
  static final long SAFETY_LIMIT_MS = 90 * 60_000L;

  /** 측정 페이스 상한(1km 7분). 이보다 느린 기록을 넣어도 측정은 이 페이스로 둔다. */
  static final double MAX_MEASURE_PACE_SEC_PER_KM = 420;

  static final int PERCEIVED_EXERTION = 3;
  static final double PACE_HALF_WIDTH = 15;
  static final long MINUTE_MS = 60_000;
  static final double TENTH_KM_METERS = 100;
  static final Duration SELECTION_DELAY = Duration.ofMinutes(2);

  /** 프로필에서 읽은 스테이지 입력. */
  record ProfileInput(
      @Nullable Axis axis,
      @Nullable Goal goal,
      @Nullable Double targetDistanceMeters,
      int weeklyFrequency) {}

  record Plan(
      UUID runId,
      RunStart start,
      Tracking tracking,
      Report report,
      Judgement judgement,
      MeasurementResult measurement,
      LadderReservation awaiting,
      StageLadderCreate ladder,
      LadderReservation applied,
      StageState stage,
      Journey journey,
      WeeklyRunGuideUpsert guide,
      AppliedProfileGoal profileGoal) {}

  private QaAssessmentFactory() {}

  /** 측정 run 이동 시간. 시작 시각을 정하려고 먼저 구한다. */
  static long movingMs(ProfileInput profile, double paceSecPerKm) {
    AppliedProfileGoal target = target(profile);
    return movingFor(target, measurePace(target, paceSecPerKm));
  }

  /** 종료 목표에 닿으면 그 시간(이동 10분 이상), 닿지 않으면 20분 달리고 멈춘다. */
  private static long movingFor(AppliedProfileGoal target, double pace) {
    long toGoal =
        target.axis() == Axis.DURATION
            ? target.goal().durationMs()
            : Math.round(target.goal().distanceMeters() * pace);
    return toGoal <= MEASURE_MS ? Math.max(toGoal, MIN_MEASURE_MS) : MEASURE_MS;
  }

  /**
   * @param startedAt 측정 run 시작 시각
   * @param paceSecPerKm 넣을 기록의 페이스
   */
  static Plan plan(
      UUID userId,
      ProfileInput profile,
      Instant startedAt,
      double paceSecPerKm,
      @Nullable UUID aiConsentId) {
    AppliedProfileGoal target = target(profile);
    Axis axis = target.axis();
    Long fixedMs = axis == Axis.DURATION ? target.goal().durationMs() : null;
    Double fixedMeters = axis == Axis.DISTANCE ? target.goal().distanceMeters() : null;
    JourneyKind kind = axis == Axis.DURATION ? JourneyKind.EXTEND : JourneyKind.REDUCE;
    double pace = measurePace(target, paceSecPerKm);
    long movingMs = movingFor(target, pace);
    boolean reachedGoal =
        (axis == Axis.DURATION ? fixedMs : Math.round(fixedMeters * pace)) <= MEASURE_MS;
    double distanceMeters = Math.round(movingMs / pace * 10) / 10.0;
    ZoneId zone = ZoneId.of(QaRunFactory.ZONE);
    LocalDate localDate = startedAt.atZone(zone).toLocalDate();
    Goal fixedGoal =
        axis == Axis.DURATION
            ? new Goal(Axis.DURATION, fixedMs, null, null, null, null)
            : new Goal(Axis.DISTANCE, null, fixedMeters, null, null, null);

    // 측정 run. 앱 AssessmentStartMapper와 같이 단계·여정 값은 비운다.
    UUID runId = UUID.randomUUID();
    RunStart start =
        new RunStart(
            RunKind.ASSESSMENT,
            new GoalSnapshot(
                GoalSnapshotKind.ASSESSMENT,
                fixedGoal,
                null,
                null,
                MeasurementConfiguration.COMFORTABLE,
                SAFETY_LIMIT_MS),
            RunMode.PHONE,
            startedAt,
            axis,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            QaRunFactory.ZONE,
            localDate,
            StageRules.week(startedAt, zone),
            QaRunFactory.DEFAULT_WEIGHT_KG,
            WeightSource.DEFAULT,
            PhonePosition.POCKET,
            null,
            aiConsentId,
            null,
            null,
            null,
            null);
    QaRunFactory.Pacing pacing = new QaRunFactory.Pacing(distanceMeters, movingMs, 7);
    Instant endedAt = startedAt.plusMillis(movingMs);
    double averagePace = movingMs / distanceMeters;
    Tracking tracking =
        new Tracking(
            endedAt,
            movingMs,
            movingMs,
            null,
            null,
            distanceMeters,
            averagePace,
            QaRunFactory.route(pacing, startedAt),
            pacing.splits(),
            List.of(),
            QaRunFactory.cadence(startedAt, movingMs),
            Math.round(movingMs / 60_000.0 * 168.0),
            List.of(),
            List.of(),
            null,
            List.of(),
            List.of(),
            TrackingEndReason.USER,
            List.of(),
            null,
            null,
            true,
            QaRunFactory.TRACKING_RULE_VERSION,
            null,
            null);
    Instant calculatedAt = endedAt.plusSeconds(1);
    Report report =
        new Report(
            null,
            null,
            null,
            null,
            new CalorieEstimate(
                QaRunFactory.DEFAULT_WEIGHT_KG,
                WeightSource.DEFAULT,
                movingMs,
                averagePace,
                QaRunFactory.MET_VERSION,
                Math.round(QaRunFactory.DEFAULT_WEIGHT_KG * distanceMeters / 1000.0 * 10) / 10.0,
                calculatedAt),
            null,
            null,
            QaRunFactory.REPORT_RULE_VERSION,
            pacing.splitPaceCv(),
            null,
            null,
            null,
            null);
    Judgement judgement =
        new Judgement(JudgementStatus.NOT_APPLICABLE, endedAt.plusSeconds(1), false, false);

    // 측정 결과와 고르기 전 제안(003 AssessmentRepositoryImpl·ProposalWriter).
    MeasurementResult measurement =
        new MeasurementResult(
            UUID.randomUUID(),
            runId,
            MeasurementType.FIRST,
            MeasurementConfiguration.COMFORTABLE,
            movingMs,
            distanceMeters,
            (double) Math.round(averagePace),
            reachedGoal ? MeasurementEndReason.GOAL : MeasurementEndReason.USER,
            PERCEIVED_EXERTION,
            true,
            null,
            endedAt,
            axis,
            fixedGoal,
            null);
    Goal first = firstGoal(kind, fixedMs, fixedMeters, distanceMeters, movingMs);
    PaceRange firstPace = paceAround(kind, first);
    Goal finalTarget = finalTarget(kind, target.goal(), fixedMs, fixedMeters);
    JourneyLadder.Plan journeyPlan =
        journeyPlan(
            new JourneyLadder.Input(kind, axis, fixedMs, fixedMeters, first, null, firstPace),
            finalTarget);
    Goal journeyGoal = journeyPlan.journeyGoal();
    LadderReservation awaiting =
        new LadderReservation(
            UUID.randomUUID(),
            measurement.id(),
            axis,
            target.goal(),
            first,
            reason(kind, fixedMs, fixedMeters, measurement, first),
            firstPace,
            null,
            null,
            null,
            LadderBoundary.INITIAL_SELECTION,
            LadderReservationStatus.AWAITING_SELECTION,
            null,
            null,
            null,
            null,
            null,
            kind);

    // "시작"을 누른 시각. 사다리·제안 적용·스테이지·여정이 같은 시각이다.
    Instant appliedAt = endedAt.plus(SELECTION_DELAY).truncatedTo(ChronoUnit.MILLIS);
    LocalDate week = StageRules.week(appliedAt, zone);
    UUID ladderId = StageIds.ladder(userId, awaiting.id());
    UUID journeyId = StageIds.journey(ladderId);
    // 늘리기·줄이기는 고른 여정 목표가 곧 최종 목표다(앱 selectJourneyGoal).
    Goal profileGoal =
        axis == Axis.DURATION
            ? new Goal(Axis.DURATION, fixedMs, journeyGoal.distanceMeters(), null, null, null)
            : new Goal(Axis.DISTANCE, null, fixedMeters, journeyGoal.targetTimeMs(), null, null);
    AppliedProfileGoal applied = new AppliedProfileGoal(axis, profileGoal, null);
    StageLadderCreate ladder =
        new StageLadderCreate(
            ladderId,
            journeyId,
            1,
            axis,
            kind,
            fixedMs,
            fixedMeters,
            axis == Axis.DURATION ? journeyGoal.distanceMeters() : null,
            axis == Axis.DISTANCE ? journeyGoal.targetTimeMs() : null,
            journeyGoal,
            false,
            StageLadderCreate.Source.FIRST_ASSESSMENT,
            null,
            awaiting.id(),
            null,
            null,
            applied,
            null,
            measurement.id(),
            1,
            first,
            journeyPlan.startVdot(),
            journeyPlan.firstGap(),
            firstPace,
            journeyPlan.maxStageNumber(),
            StageRules.VERSION,
            appliedAt,
            appliedAt);
    StageRules.Step step = StageRules.step(ladder, 1);
    StageState stage =
        new StageState(
            1,
            appliedAt,
            axis,
            step.maintenanceGoal(),
            step.challengeGoal(),
            step.paceRange(),
            ladderId,
            1,
            first,
            measurement.id(),
            0,
            week,
            journeyId,
            kind);
    LadderReservation appliedReservation =
        awaiting
            .withChoice(LadderChoice.DEFAULT)
            .withSelectedFirstGoal(first)
            .withSelectedAt(appliedAt)
            .withStatus(LadderReservationStatus.APPLIED)
            .withAppliedLadderId(ladderId)
            .withStartStageNumber(1)
            .withAppliedAt(appliedAt)
            .withAppliedWeek(week)
            .withAppliedJourneyId(journeyId);
    Journey journey =
        new Journey(
            journeyId,
            kind,
            axis,
            fixedGoal,
            journeyGoal,
            ladderId,
            journeyPlan.maxStageNumber(),
            JourneyStartBasis.MEASUREMENT,
            measurement.id(),
            appliedAt,
            null,
            null);
    WeeklyRunGuideUpsert guide =
        new WeeklyRunGuideUpsert(
            week,
            QaRunFactory.ZONE,
            profile.weeklyFrequency(),
            axis,
            StageRules.slots(profile.weeklyFrequency()),
            List.of(),
            null);
    return new Plan(
        runId,
        start,
        tracking,
        report,
        judgement,
        measurement,
        awaiting,
        ladder,
        appliedReservation,
        stage,
        journey,
        guide,
        applied);
  }

  /** 프로필 축·목표를 여정 축·고정값·최종 목표로 읽는다. 체중 줄이기는 시간 고정 30분, 빈 값은 30분·5km다. */
  static AppliedProfileGoal target(ProfileInput profile) {
    AppliedProfileGoal target =
        StageRuleValidator.profileTarget(
            profile.axis(), profile.goal(), profile.targetDistanceMeters());
    if (target == null) throw new IllegalArgumentException("axis");
    return target;
  }

  /** 넣을 기록 페이스로 재되, 1단계가 걷기 기준보다 느려지지 않을 만큼 빠르게 맞춘다. */
  private static double measurePace(AppliedProfileGoal target, double paceSecPerKm) {
    Axis axis = target.axis();
    Long fixedMs = axis == Axis.DURATION ? target.goal().durationMs() : null;
    Double fixedMeters = axis == Axis.DISTANCE ? target.goal().distanceMeters() : null;
    JourneyKind kind = axis == Axis.DURATION ? JourneyKind.EXTEND : JourneyKind.REDUCE;
    double pace = Math.min(paceSecPerKm, MAX_MEASURE_PACE_SEC_PER_KM);
    while (pace > AdminQaRunService.MIN_PACE_SEC_PER_KM) {
      long moving = movingFor(target, pace);
      Goal first =
          firstGoal(kind, fixedMs, fixedMeters, Math.round(moving / pace * 10) / 10.0, moving);
      if (paceOf(kind, first) <= StageRuleValidator.WALKING_PACE_SEC_PER_KM - 1) return pace;
      pace -= 15;
    }
    return AdminQaRunService.MIN_PACE_SEC_PER_KM;
  }

  /** 측정 근거 1단계(004 FR-008). 서버 StageRuleValidator.scoredFirstGoals와 같은 계산이다. */
  static Goal firstGoal(
      JourneyKind kind,
      Long fixedMs,
      Double fixedMeters,
      double distanceMeters,
      double durationMs) {
    double vdot = Vdot.of(distanceMeters, durationMs);
    Goal goal;
    if (kind == JourneyKind.EXTEND) {
      double distance =
          JourneyLadder.floorTo(
              Vdot.distanceFor(vdot, fixedMs) * StageRuleValidator.FIRST_STAGE_RATIO, 10);
      goal = new Goal(Axis.DURATION, fixedMs, distance, null, null, null);
    } else {
      long record =
          (long)
              JourneyLadder.ceilTo(
                  Vdot.durationFor(vdot, fixedMeters) / StageRuleValidator.FIRST_STAGE_RATIO,
                  1_000);
      goal = new Goal(Axis.DISTANCE, null, fixedMeters, record, null, null);
    }
    Goal limit = JourneyLadder.scoredLimit(kind, fixedMs, fixedMeters);
    return JourneyLadder.isHarderOrEqual(kind, goal, limit) ? limit : goal;
  }

  private static double paceOf(JourneyKind kind, Goal goal) {
    return kind == JourneyKind.EXTEND
        ? goal.durationMs().doubleValue() / goal.distanceMeters()
        : goal.targetTimeMs().doubleValue() / goal.distanceMeters();
  }

  /** 1단계 목표 페이스 ± 15초/km(004 FR-007). */
  static PaceRange paceAround(JourneyKind kind, Goal first) {
    double center = paceOf(kind, first);
    double fast = Math.max(1.0, center - PACE_HALF_WIDTH);
    return new PaceRange(fast, Math.max(fast, center + PACE_HALF_WIDTH));
  }

  /** 프로필 최종 목표를 FR-010 상한으로 자른 값. 없으면 null이다. */
  @Nullable
  private static Goal finalTarget(
      JourneyKind kind, Goal profileGoal, Long fixedMs, Double fixedMeters) {
    Goal limit = JourneyLadder.scoredLimit(kind, fixedMs, fixedMeters);
    if (kind == JourneyKind.EXTEND) {
      if (profileGoal.distanceMeters() == null) return null;
      return new Goal(
          Axis.DURATION,
          fixedMs,
          Math.min(profileGoal.distanceMeters(), limit.distanceMeters()),
          null,
          null,
          null);
    }
    if (profileGoal.targetTimeMs() == null) return null;
    return new Goal(
        Axis.DISTANCE,
        null,
        fixedMeters,
        Math.max(profileGoal.targetTimeMs(), limit.targetTimeMs()),
        null,
        null);
  }

  /**
   * 앱 첫 여정 기본 목표(DefaultJourneyRules.scoredPreview). 최종 목표가 1단계보다 어렵고 30단계 안에 닿으면 그 값, 아니면 닿을 수 있는
   * 가장 어려운 값을 쉬운 쪽 입력 단위(늘리기 0.1km 내림, 줄이기 1분 올림)로 맞춘 값이다.
   */
  static JourneyLadder.Plan journeyPlan(JourneyLadder.Input input, @Nullable Goal finalTarget) {
    JourneyKind kind = input.kind();
    Goal first = input.firstStageGoal();
    if (finalTarget != null && harder(kind, finalTarget, first)) {
      try {
        return JourneyLadder.create(withGoal(input, finalTarget));
      } catch (IllegalArgumentException unreachable) {
        // 닿지 않으면 닿을 수 있는 값으로 내린다.
      }
    }
    Goal raw = JourneyLadder.create(input).journeyGoal();
    Goal aligned = alignEasier(kind, raw);
    return JourneyLadder.create(withGoal(input, harder(kind, aligned, first) ? aligned : raw));
  }

  private static JourneyLadder.Input withGoal(JourneyLadder.Input input, Goal goal) {
    return new JourneyLadder.Input(
        input.kind(),
        input.axis(),
        input.fixedDurationMs(),
        input.targetDistanceMeters(),
        input.firstStageGoal(),
        goal,
        input.firstPaceRange());
  }

  private static boolean harder(JourneyKind kind, Goal goal, Goal other) {
    return kind == JourneyKind.EXTEND
        ? goal.distanceMeters() > other.distanceMeters()
        : goal.targetTimeMs() < other.targetTimeMs();
  }

  private static Goal alignEasier(JourneyKind kind, Goal goal) {
    if (kind == JourneyKind.REDUCE) {
      long record = goal.targetTimeMs();
      return goal.withTargetTimeMs(Math.floorDiv(record + MINUTE_MS - 1, MINUTE_MS) * MINUTE_MS);
    }
    return goal.withDistanceMeters(JourneyLadder.floorTo(goal.distanceMeters(), TENTH_KM_METERS));
  }

  /** 003 LadderRecommender 이유 한 줄. 예: "3km를 20분에 달렸으니 30분 동안 3.97km부터 시작해요". */
  static String reason(
      JourneyKind kind, Long fixedMs, Double fixedMeters, MeasurementResult m, Goal first) {
    String distance = distance(m.distanceMeters());
    String goal =
        kind == JourneyKind.EXTEND
            ? duration(fixedMs) + " 동안 " + distance(first.distanceMeters())
            : distance(fixedMeters) + " " + duration(first.targetTimeMs());
    return distance
        + eulReul(distance)
        + " "
        + duration(m.sustainedMs())
        + "에 달렸으니 "
        + goal
        + "부터 시작해요";
  }

  static String duration(long ms) {
    long totalSeconds = ms / 1_000;
    long minutes = totalSeconds / 60;
    long seconds = totalSeconds % 60;
    if (minutes == 0) return seconds + "초";
    if (seconds == 0) return minutes + "분";
    return minutes + "분 " + seconds + "초";
  }

  static String distance(double meters) {
    if (meters < 1_000) return ((long) meters) + "m";
    BigDecimal km =
        new BigDecimal(meters / 1_000).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
    return km.toPlainString() + "km";
  }

  private static String eulReul(String word) {
    char last = word.charAt(word.length() - 1);
    if (last < '가' || last > '힣') return "를";
    return (last - '가') % 28 != 0 ? "을" : "를";
  }
}
