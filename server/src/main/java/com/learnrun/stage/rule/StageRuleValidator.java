package com.learnrun.stage.rule;

import static com.learnrun.stage.rule.StageRules.violation;

import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.*;
import com.learnrun.stage.ladder.StageLadder;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.weekly.WeeklyRunGuideUpsert;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 004가 소유한 규칙만 검증한다. 상태 전이와 승급 쓰기는 001·클라이언트가 맡는다. */
@Component
@RequiredArgsConstructor
public class StageRuleValidator {
  /** FR-008 측정 근거 1단계 비율. 시간 고정 거리 × 0.9, 거리 고정 기록 ÷ 0.9. */
  public static final double FIRST_STAGE_RATIO = 0.9;

  /** FR-036 걷기 기준. 1단계 목표 페이스가 1km당 8분 30초보다 느리면 버티기다. */
  public static final double WALKING_PACE_SEC_PER_KM = 510;

  /** FR-007 1단계 페이스 범위 폭(중심 ± 15초/km). */
  static final double PACE_HALF_WIDTH = 15;

  private final StageStore store;
  private final FoundationRepository foundation;
  private final JdbcTemplate jdbc;

  /**
   * 여정 생성 검증(research §11, stage-api 2.0.0 StageLadderCreate). stage-1.x 사다리와 RECORD 축은 배포 첫날부터 만들지
   * 않는다. 칸 계산 값은 같은 규칙으로 다시 풀어 비교하고, 1단계는 source별 근거로 다시 계산할 수 있는 만큼 확인한다.
   */
  public void ladder(UUID user, StageLadderCreate l) {
    if (StageRules.legacy(l) || !StageRules.VERSION.equals(l.ruleVersion()))
      throw violation("RULE_VERSION");
    if (l.axis() != Axis.DURATION && l.axis() != Axis.DISTANCE) throw violation("STAGE_AXIS");
    if (l.firstStageNumber() != 1) throw violation("FIRST_STAGE_NUMBER");
    if (l.createdAt().isAfter(l.appliedAt())) throw violation("LADDER_TIMESTAMPS");
    journeyPlan(l);
    if (l.appliedProfileGoal() != null && !profileMatches(l, l.appliedProfileGoal()))
      throw violation("APPLIED_PROFILE_GOAL");
    journeyIndex(user, l);
    var state = foundation.load(user);
    switch (l.source()) {
      case FIRST_ASSESSMENT, REASSESSMENT -> measurementJourney(user, l, state);
      case LEGACY_RESET -> legacyReset(user, l, state);
      case NEXT_JOURNEY -> nextJourney(user, l, state);
      case GOAL_CHANGE -> goalChange(user, l, state);
    }
  }

  /** 종류·고정값·최종 목표·세계 기록 범위를 보고 단계 수·첫 칸·여정 목표를 다시 풀어 비교한다(FR-007·FR-010). */
  private static void journeyPlan(StageLadderCreate l) {
    if (l.kind() == null || !l.kind().allows(l.axis())) throw violation("JOURNEY_KIND");
    boolean duration = l.axis() == Axis.DURATION;
    if (duration
        ? l.fixedDurationMs() == null
            || l.fixedDurationMs() < JourneyLadder.MIN_DURATION_MS
            || l.fixedDurationMs() > JourneyLadder.MAX_DURATION_MS
            || l.targetDistanceMeters() != null
            || l.finalTargetRecordMs() != null
        : l.targetDistanceMeters() == null
            || !Double.isFinite(l.targetDistanceMeters())
            || l.targetDistanceMeters() < JourneyLadder.MIN_DISTANCE_METERS
            || l.targetDistanceMeters() > JourneyLadder.MAX_DISTANCE_METERS
            || l.fixedDurationMs() != null
            || l.finalTargetDistanceMeters() != null) throw violation("FIXED_VALUE");
    if (l.finalTargetDistanceMeters() != null
        && !distanceInRange(l.fixedDurationMs(), l.finalTargetDistanceMeters()))
      throw violation("WORLD_RECORD_LIMIT");
    if (l.finalTargetRecordMs() != null
        && !WorldRecordLimit.recordInRange(l.targetDistanceMeters(), l.finalTargetRecordMs()))
      throw violation("WORLD_RECORD_LIMIT");
    for (Goal goal : List.of(l.firstStageGoal(), l.journeyGoal())) {
      if (l.kind() == JourneyKind.EXTEND
          && goal.distanceMeters() != null
          && !distanceInRange(l.fixedDurationMs(), goal.distanceMeters()))
        throw violation("WORLD_RECORD_LIMIT");
      if (l.kind() == JourneyKind.REDUCE
          && goal.targetTimeMs() != null
          && !WorldRecordLimit.recordInRange(l.targetDistanceMeters(), goal.targetTimeMs()))
        throw violation("WORLD_RECORD_LIMIT");
    }
    Goal full = fullGoal(l);
    Goal input;
    if (!l.intermediateGoal()) {
      if (full != null && !full.equals(l.journeyGoal())) throw violation("JOURNEY_GOAL");
      input = full;
    } else {
      // 중간 목표는 30단계로 닿지 않는 최종 목표(버티기는 고정값)보다 쉬운 값이어야 한다.
      if (full == null || harderOrEqual(l.kind(), l.axis(), l.journeyGoal(), full))
        throw violation("INTERMEDIATE_GOAL");
      try {
        JourneyLadder.create(input(l, full));
        throw violation("INTERMEDIATE_GOAL");
      } catch (JourneyLadder.UnreachableException expected) {
        // 최종 목표에 닿지 않으므로 중간 목표를 고를 수 있다.
      } catch (IllegalArgumentException invalid) {
        throw violation("JOURNEY_GOAL");
      }
      input = l.journeyGoal();
    }
    JourneyLadder.Plan plan;
    try {
      plan = JourneyLadder.create(input(l, input));
    } catch (JourneyLadder.UnreachableException e) {
      throw violation(
          l.intermediateGoal() ? "INTERMEDIATE_GOAL_OUT_OF_RANGE" : "INTERMEDIATE_GOAL_REQUIRED");
    } catch (IllegalArgumentException e) {
      throw violation("JOURNEY_GOAL");
    }
    if (plan.maxStageNumber() != l.maxStageNumber()
        || !plan.journeyGoal().equals(l.journeyGoal())
        || !close(plan.firstGap(), l.firstGap())
        || (plan.startVdot() == null
            ? l.startVdot() != null
            : l.startVdot() == null || !close(plan.startVdot(), l.startVdot())))
      throw violation("JOURNEY_PLAN");
    // 1단계 페이스 범위는 1단계 목표 페이스 ± 15초/km(FR-007). 버티기 중심은 측정 구간 평균이라 서버가 다시 구하지 않는다.
    if (l.kind() != JourneyKind.HOLD) {
      Goal first = l.firstStageGoal();
      double center =
          l.kind() == JourneyKind.EXTEND
              ? first.durationMs().doubleValue() / first.distanceMeters()
              : first.targetTimeMs().doubleValue() / first.distanceMeters();
      PaceRange pace = l.firstPaceRange();
      double fast = Math.max(JourneyLadder.PACE_FLOOR_SEC_PER_KM, center - PACE_HALF_WIDTH);
      if (!close(pace.fastSecPerKm(), fast)
          || !close(pace.slowSecPerKm(), Math.max(fast, center + PACE_HALF_WIDTH)))
        throw violation("FIRST_PACE");
    }
  }

  private static JourneyLadder.Input input(StageLadderCreate l, Goal journeyGoal) {
    return new JourneyLadder.Input(
        l.kind(),
        l.axis(),
        l.fixedDurationMs(),
        l.targetDistanceMeters(),
        l.firstStageGoal(),
        journeyGoal,
        l.firstPaceRange());
  }

  /** 중간 목표가 아닐 때의 여정 목표. 버티기는 고정값, 늘리기·줄이기는 최종 목표(비었으면 null)다. */
  private static Goal fullGoal(StageLadderCreate l) {
    return switch (l.kind()) {
      case HOLD -> fixedGoal(l.axis(), l.fixedDurationMs(), l.targetDistanceMeters());
      case EXTEND ->
          l.finalTargetDistanceMeters() == null
              ? null
              : new Goal(
                  Axis.DURATION,
                  l.fixedDurationMs(),
                  l.finalTargetDistanceMeters(),
                  null,
                  null,
                  null);
      case REDUCE ->
          l.finalTargetRecordMs() == null
              ? null
              : new Goal(
                  Axis.DISTANCE,
                  null,
                  l.targetDistanceMeters(),
                  l.finalTargetRecordMs(),
                  null,
                  null);
    };
  }

  private static Goal fixedGoal(Axis axis, Long durationMs, Double distanceMeters) {
    return axis == Axis.DURATION
        ? new Goal(Axis.DURATION, durationMs, null, null, null, null)
        : new Goal(Axis.DISTANCE, null, distanceMeters, null, null, null);
  }

  private static boolean harderOrEqual(JourneyKind kind, Axis axis, Goal goal, Goal other) {
    if (kind != JourneyKind.HOLD) return JourneyLadder.isHarderOrEqual(kind, goal, other);
    return axis == Axis.DURATION
        ? goal.durationMs() >= other.durationMs()
        : goal.distanceMeters() >= other.distanceMeters();
  }

  private static boolean distanceInRange(long durationMs, double distanceMeters) {
    return distanceMeters <= JourneyLadder.MAX_DISTANCE_METERS
        && WorldRecordLimit.distanceInRange(durationMs, distanceMeters);
  }

  private static boolean close(double expected, Double actual) {
    return actual != null && Math.abs(expected - actual) <= Vdot.TOLERANCE;
  }

  /** 비어 있는 시간 고정·거리 고정 값(002 data-model 1.1). */
  static final long DEFAULT_FIXED_DURATION_MS = 1_800_000L;

  static final double DEFAULT_FIXED_DISTANCE_METERS = 5_000.0;

  /**
   * 프로필 목표를 여정의 적용 프로필 목표로 읽는다(002 data-model 1.1 {@code ProfileStageTarget}, FR-042). 이어 달리는 시간 →
   * 시간 고정(목표 거리는 최종 목표), 달리는 거리 → 거리 고정, 기록 줄이기 → 거리 고정 + 목표 기록, WEIGHT → 시간 고정 30분이다. 값이 비면
   * 30분·5km다. 고정 거리는 goal.distanceMeters에만 두고 targetDistanceMeters는 비운다(RECORD 프로필 전용 값이라 스테이지 축으로
   * 바꾸면 지운다, 002 data-model 1.1). 축이 없으면 null이다.
   */
  public static StageLadderCreate.AppliedProfileGoal profileTarget(
      Axis axis, Goal goal, Double targetDistanceMeters) {
    if (axis == null) return null;
    return switch (axis) {
      case DURATION ->
          durationTarget(
              goal != null && goal.durationMs() != null
                  ? goal.durationMs()
                  : DEFAULT_FIXED_DURATION_MS,
              goal == null ? null : goal.distanceMeters());
      case WEIGHT -> durationTarget(DEFAULT_FIXED_DURATION_MS, null);
      case DISTANCE ->
          distanceTarget(
              goal != null && goal.distanceMeters() != null
                  ? goal.distanceMeters()
                  : DEFAULT_FIXED_DISTANCE_METERS,
              goal == null ? null : goal.targetTimeMs());
      case RECORD ->
          distanceTarget(
              targetDistanceMeters != null
                  ? targetDistanceMeters
                  : goal != null && goal.distanceMeters() != null
                      ? goal.distanceMeters()
                      : DEFAULT_FIXED_DISTANCE_METERS,
              goal == null ? null : goal.targetTimeMs());
    };
  }

  private static StageLadderCreate.AppliedProfileGoal durationTarget(
      long fixedMs, Double finalDistanceMeters) {
    return new StageLadderCreate.AppliedProfileGoal(
        Axis.DURATION,
        new Goal(Axis.DURATION, fixedMs, finalDistanceMeters, null, null, null),
        null);
  }

  private static StageLadderCreate.AppliedProfileGoal distanceTarget(
      double fixedMeters, Long finalRecordMs) {
    return new StageLadderCreate.AppliedProfileGoal(
        Axis.DISTANCE, new Goal(Axis.DISTANCE, null, fixedMeters, finalRecordMs, null, null), null);
  }

  /** 적용한 프로필 목표가 여정의 축·고정값·최종 목표와 같은지. */
  private static boolean profileMatches(
      StageLadderCreate l, StageLadderCreate.AppliedProfileGoal profile) {
    Goal goal = profile.goal();
    if (profile.axis() != l.axis() || goal == null || goal.axis() != l.axis()) return false;
    return l.axis() == Axis.DURATION
        ? Objects.equals(goal.durationMs(), l.fixedDurationMs())
            && Objects.equals(goal.distanceMeters(), l.finalTargetDistanceMeters())
            && profile.targetDistanceMeters() == null
        : Objects.equals(goal.distanceMeters(), l.targetDistanceMeters())
            && Objects.equals(goal.targetTimeMs(), l.finalTargetRecordMs())
            && profile.targetDistanceMeters() == null;
  }

  /** 첫 여정(FIRST_ASSESSMENT·LEGACY_RESET)은 1번, 나머지는 서버가 아는 직전 여정 + 1번이다(FR-034). */
  private void journeyIndex(UUID user, StageLadderCreate l) {
    var latest =
        store.ladders(user).stream()
            .map(StageLadder::value)
            .filter(it -> !StageRules.legacy(it))
            .max(Comparator.comparingInt(StageLadderCreate::journeyIndex))
            .orElse(null);
    boolean first =
        l.source() == StageLadderCreate.Source.FIRST_ASSESSMENT
            || l.source() == StageLadderCreate.Source.LEGACY_RESET;
    if (first) {
      if (l.previousLadderId() != null || l.journeyIndex() != 1 || latest != null)
        throw violation("JOURNEY_INDEX");
      return;
    }
    if (l.previousLadderId() == null
        || latest == null
        || !latest.id().equals(l.previousLadderId())
        || l.journeyIndex() != latest.journeyIndex() + 1) throw violation("JOURNEY_INDEX");
  }

  /** 첫 측정·재측정 새 여정. 예약·측정 근거와 측정으로 다시 계산한 1단계를 본다. */
  private void measurementJourney(UUID user, StageLadderCreate l, FoundationSnapshot state) {
    boolean first = l.source() == StageLadderCreate.Source.FIRST_ASSESSMENT;
    if (l.ladderReservationId() == null
        || l.goalChangeReservationId() != null
        || l.profileChangeId() != null
        || l.basisMeasurementId() == null) throw violation("LADDER_BASIS");
    if (!StageIds.ladder(user, l.ladderReservationId()).equals(l.id()))
      throw violation("LADDER_ID");
    if (first ? state.stage() != null : state.stage() == null) throw violation("JOURNEY_STAGE");
    LadderReservation r = state.ladderReservations().get(l.ladderReservationId());
    MeasurementResult m = state.measurements().get(l.basisMeasurementId());
    if (r == null
        || m == null
        || !r.measurementId().equals(m.id())
        || !m.valid()
        || m.type() != (first ? MeasurementType.FIRST : MeasurementType.REASSESSMENT)
        || r.axis() != l.axis()
        || (l.basisRunId() != null && !m.runId().equals(l.basisRunId()))
        || r.boundary() != LadderBoundary.INITIAL_SELECTION
        || (r.journeyKind() != null && r.journeyKind() != l.kind())
        || r.status() == LadderReservationStatus.CANCELLED
        || r.status() == LadderReservationStatus.KEPT) throw violation("RESERVATION_REFERENCE");
    if (r.selectedFirstGoal() != null && !r.selectedFirstGoal().equals(l.firstStageGoal()))
      throw violation("SELECTED_GOAL");
    if (r.selectedAt() != null && r.selectedAt().isAfter(l.appliedAt()))
      throw violation("SELECTION_TIMESTAMPS");
    measuredFirstStage(l, m);
  }

  /** stage-1.x 사다리만 있던 계정을 마지막 적용 측정으로 첫 여정으로 바꾼다(research §15). */
  private static void legacyReset(UUID user, StageLadderCreate l, FoundationSnapshot state) {
    if (l.ladderReservationId() != null
        || l.goalChangeReservationId() != null
        || l.profileChangeId() != null
        || l.basisMeasurementId() == null) throw violation("LADDER_BASIS");
    if (!StageIds.legacyReset(user, l.basisMeasurementId()).equals(l.id()))
      throw violation("LADDER_ID");
    var stage = state.stage();
    MeasurementResult m = state.measurements().get(l.basisMeasurementId());
    if (stage == null
        || stage.journeyId() != null
        || !stage.assessmentId().equals(l.basisMeasurementId())
        || m == null
        || !m.valid()
        || (l.basisRunId() != null && !m.runId().equals(l.basisRunId())))
      throw violation("LEGACY_RESET_BASIS");
    measuredFirstStage(l, m);
  }

  /** 마지막 단계를 깨고 다음 목표를 정한 여정(FR-039·FR-040). */
  private void nextJourney(UUID user, StageLadderCreate l, FoundationSnapshot state) {
    if (l.ladderReservationId() != null
        || l.goalChangeReservationId() != null
        || l.profileChangeId() == null
        || l.appliedProfileGoal() == null
        || (l.basisRunId() == null && l.basisMeasurementId() == null))
      throw violation("LADDER_BASIS");
    profileChange(user, l);
    if (l.basisMeasurementId() != null) {
      // 긴 휴식 뒤 다시 잰 다음 여정은 첫 여정과 같은 규칙이다.
      MeasurementResult m = state.measurements().get(l.basisMeasurementId());
      if (m == null
          || !m.valid()
          || m.measuredAt().isAfter(l.appliedAt())
          || (l.basisRunId() != null && !m.runId().equals(l.basisRunId())))
        throw violation("MEASUREMENT_REFERENCE");
      measuredFirstStage(l, m);
      return;
    }
    var previous = store.ladder(user, l.previousLadderId()).value();
    RunData run = run(user, l.basisRunId());
    if (run == null
        || run.start().kind() != RunKind.CHALLENGE
        || run.judgement() == null
        || run.judgement().status() != JudgementStatus.PASSED
        || !StageRules.sameJourney(previous, run.start())
        || !Objects.equals(run.start().challengeStageNumber(), previous.maxStageNumber())
        || run.tracking() == null
        || run.tracking().endedAt() == null
        || run.tracking().endedAt().isAfter(l.appliedAt())) throw violation("BASIS_RUN_REFERENCE");
    // 같은 종류·같은 고정값이면 그 run의 실제 값을 0.9 없이 쓴다. 단위로 내리거나 올린 값까지 받는다.
    if (previous.kind() == l.kind()
        && Objects.equals(previous.fixedDurationMs(), l.fixedDurationMs())
        && Objects.equals(previous.targetDistanceMeters(), l.targetDistanceMeters())
        && !actualMatches(l, run)) throw violation("NEXT_JOURNEY_FIRST_STAGE");
  }

  private static boolean actualMatches(StageLadderCreate l, RunData run) {
    Goal first = l.firstStageGoal();
    Report report = run.report();
    return switch (l.kind()) {
      case EXTEND -> {
        var f = report == null ? null : report.fixedTimeDistanceMeasurement();
        yield f != null
            && Objects.equals(f.fixedDurationMs(), l.fixedDurationMs())
            && first.distanceMeters() <= f.distanceMeters() + Vdot.TOLERANCE
            && f.distanceMeters() - first.distanceMeters() < JourneyLadder.DISTANCE_ROUNDING_METERS;
      }
      case REDUCE -> {
        var m = report == null ? null : report.targetDistanceMeasurement();
        yield m != null
            && Objects.equals(m.targetDistanceMeters(), l.targetDistanceMeters())
            && first.targetTimeMs() >= m.movingMs()
            && first.targetTimeMs() - m.movingMs() < JourneyLadder.TIME_ROUNDING_MS;
      }
      // 버티기 다음 같은 고정값 버티기는 여정 목표가 고정값이라 생기지 않는다.
      case HOLD -> false;
    };
  }

  /** 목표 변경 여정(FR-042). 가장 최근 통과한 기록 도전, 없으면 마지막 적용 측정이 근거다. */
  private void goalChange(UUID user, StageLadderCreate l, FoundationSnapshot state) {
    if (l.ladderReservationId() != null
        || (l.goalChangeReservationId() == null) == (l.profileChangeId() == null)
        || l.basisRunId() == null) throw violation("GOAL_CHANGE_BASIS");
    if (!StageIds.ladder(
            user,
            l.goalChangeReservationId() != null ? l.goalChangeReservationId() : l.profileChangeId())
        .equals(l.id())) throw violation("LADDER_ID");
    if (l.profileChangeId() != null) {
      if (l.appliedProfileGoal() == null) throw violation("PROFILE_CHANGE_ID");
      profileChange(user, l);
    }
    if (l.goalChangeReservationId() != null) {
      GoalChange change = state.goalChanges().get(l.goalChangeReservationId());
      if (change == null
          || change.status() == GoalChangeStatus.CANCELLED
          || change.field() == GoalChangeField.WEEKLY_FREQUENCY)
        throw violation("GOAL_CHANGE_REFERENCE");
      if (l.appliedAt()
          .atZone(java.time.ZoneId.of(change.zoneId()))
          .toLocalDate()
          .isBefore(change.effectiveOn())) throw violation("GOAL_CHANGE_TOO_EARLY");
      if (change.field() == GoalChangeField.AXIS
          && Axis.valueOf(change.newValue().asText()).stageAxis() != l.axis())
        throw violation("GOAL_CHANGE_AXIS");
      if (change.field() == GoalChangeField.GOAL) {
        var changed = store.read(change.newValue().toString(), Goal.class);
        var target = profileTarget(changed.axis(), changed, changed.distanceMeters());
        if (target.axis() != l.axis()
            || (l.appliedProfileGoal() != null && !target.equals(l.appliedProfileGoal())))
          throw violation("GOAL_CHANGE_GOAL");
      }
    }
    if (l.basisMeasurementId() != null) {
      var m = state.measurements().get(l.basisMeasurementId());
      if (m == null || !m.valid() || !m.runId().equals(l.basisRunId()))
        throw violation("MEASUREMENT_REFERENCE");
    }
    RunData run = run(user, l.basisRunId());
    if (run == null) throw violation("BASIS_RUN_REFERENCE");
    goalChangeFirstStage(user, l, state, run);
  }

  /** profileChangeId가 직전 여정과 적용한 프로필 목표로 만든 값이고 그 프로필이 지금 서버 프로필과 같은지. */
  private void profileChange(UUID user, StageLadderCreate l) {
    if (!StageIds.profileChange(l.previousLadderId(), l.appliedProfileGoal())
        .equals(l.profileChangeId())) throw violation("PROFILE_CHANGE_ID");
    // 서버 프로필도 앱 ProfileStageTarget과 같은 매핑으로 스테이지 축·고정값·최종 목표로 읽어 비교한다(T161).
    var profiles =
        jdbc.query(
            "SELECT axis,goal,target_distance_meters FROM user_profiles WHERE user_id=?",
            (rs, n) ->
                profileTarget(
                    rs.getString(1) == null ? null : Axis.valueOf(rs.getString(1)),
                    rs.getString(2) == null ? null : store.read(rs.getString(2), Goal.class),
                    (Double) rs.getObject(3)),
            user);
    if (profiles.isEmpty() || !l.appliedProfileGoal().equals(profiles.get(0)))
      throw violation("PROFILE_GOAL_SNAPSHOT");
  }

  /**
   * 측정 근거 1단계(FR-008·FR-036, research §9·§12). VDOT 환산값 × 0.9(시간 고정, 10m 내림)·÷ 0.9(거리 고정, 1초 올림)이고
   * 목표 페이스가 걷기 기준보다 느리면 버티기이고 버티기 1단계는 측정의 쉬지 않고 달린 값 × 0.9다. 2026-11-09부터 처음 달려요(이전 WALK_RUN 측정
   * 포함)도 같은 규칙이다(003 FR-013, 004 T167). 업데이트 전 앱이 만든 처음 달려요 버티기 사다리는 {@link #legacyWalkRunHold}로
   * 받는다.
   */
  private static void measuredFirstStage(StageLadderCreate l, MeasurementResult m) {
    if (legacyWalkRunHold(l, m)) return;
    var scored = scoredFirstGoals(l, m.distanceMeters(), m.sustainedMs(), FIRST_STAGE_RATIO);
    boolean walking =
        scored.isEmpty()
            || pace(l.axis(), l.fixedDurationMs(), l.targetDistanceMeters(), scored.get(0))
                > WALKING_PACE_SEC_PER_KM;
    if (walking != (l.kind() == JourneyKind.HOLD)) throw violation("JOURNEY_KIND_BASIS");
    if (!walking) {
      if (!scored.contains(l.firstStageGoal())) throw violation("FIRST_STAGE_GOAL");
      return;
    }
    Goal hold = holdFirstGoal(l, m.distanceMeters(), m.sustainedMs());
    if (!hold.equals(l.firstStageGoal())) throw violation("FIRST_STAGE_GOAL");
  }

  /**
   * 2026-11-09 전 앱은 처음 달려요(WALK_RUN) 측정을 페이스와 관계없이 버티기로 보고 가장 긴 연속 구간 × 0.9로 1단계를 정했다. 서버는 그 구간을
   * 모르므로 그때와 같이 1단계가 측정 전체 값 × 0.9보다 어렵지 않은지만 본다. 업데이트 전에 만들어 둔 사다리가 동기화에서 거절되지 않게 하는 호환 분기이고, 새 앱은
   * 처음 달려요도 다른 측정과 같은 규칙으로 만든다(003 FR-013, 004 T167).
   */
  private static boolean legacyWalkRunHold(StageLadderCreate l, MeasurementResult m) {
    if (!legacyWalkRunHoldKind(l, m)) return false;
    Goal hold = holdFirstGoal(l, m.distanceMeters(), m.sustainedMs());
    if (harderOrEqual(JourneyKind.HOLD, l.axis(), l.firstStageGoal(), hold)
        && !hold.equals(l.firstStageGoal())) throw violation("FIRST_STAGE_GOAL");
    return true;
  }

  private static boolean legacyWalkRunHoldKind(StageLadderCreate l, MeasurementResult m) {
    return m.configuration() == MeasurementConfiguration.WALK_RUN && l.kind() == JourneyKind.HOLD;
  }

  /**
   * 목표 변경 1단계(FR-042). 근거 기록의 VDOT 환산값을 새 고정값을 해 본 적이 있으면 그대로, 없으면 × 0.9·÷ 0.9와 버티기 조건으로 쓴다. 해 본 적
   * 있는지는 앱이 모든 기록에서 판단하므로 서버는 두 값 중 하나인지 본다. 근거 run이 중간에 끊겨 최대 연속 구간의 거리를 모르면 값은 비교하지 않는다.
   */
  private void goalChangeFirstStage(
      UUID user, StageLadderCreate l, FoundationSnapshot state, RunData run) {
    List<UUID> latest =
        jdbc.queryForList(
            """
            SELECT id FROM runs WHERE user_id=? AND kind='CHALLENGE' AND judgement_status='PASSED'
            AND ended_at IS NOT NULL AND ended_at<=? AND CAST(judgement->>'finalizedAt' AS timestamptz)<=?
            ORDER BY ended_at DESC,id DESC LIMIT 1
            """,
            UUID.class,
            user,
            l.appliedAt().atOffset(java.time.ZoneOffset.UTC),
            l.appliedAt().atOffset(java.time.ZoneOffset.UTC));
    MeasurementResult measurement = null;
    if (!latest.isEmpty()) {
      if (!latest.get(0).equals(l.basisRunId()) || l.basisMeasurementId() != null)
        throw violation("LATEST_PASSED_BASIS");
    } else {
      measurement =
          state.stage() == null ? null : state.measurements().get(state.stage().assessmentId());
      if (measurement == null
          || !measurement.valid()
          || measurement.measuredAt().isAfter(l.appliedAt())
          || !measurement.id().equals(l.basisMeasurementId())
          || !measurement.runId().equals(l.basisRunId()))
        throw violation("APPLIED_MEASUREMENT_BASIS");
    }
    var t = run.tracking();
    if (t == null || t.endedAt() == null || t.endedAt().isAfter(l.appliedAt()))
      throw violation("BASIS_TRACKING");
    double distance;
    double duration;
    if (measurement != null) {
      distance = measurement.distanceMeters();
      duration = measurement.sustainedMs();
    } else if (t.maxContinuousMovingMs() != null
        && t.maxContinuousMovingMs() == t.movingMs()
        && t.distanceMeters() > 0
        && t.movingMs() > 0) {
      distance = t.distanceMeters();
      duration = t.movingMs();
    } else return;
    var ratio = scoredFirstGoals(l, distance, duration, FIRST_STAGE_RATIO);
    var tried = scoredFirstGoals(l, distance, duration, 1.0);
    boolean walking =
        (measurement != null && legacyWalkRunHoldKind(l, measurement))
            || ratio.isEmpty()
            || pace(l.axis(), l.fixedDurationMs(), l.targetDistanceMeters(), ratio.get(0))
                > WALKING_PACE_SEC_PER_KM;
    if (l.kind() == JourneyKind.HOLD) {
      if (!walking) throw violation("JOURNEY_KIND_BASIS");
      Goal hold = holdFirstGoal(l, distance, duration);
      if (harderOrEqual(JourneyKind.HOLD, l.axis(), l.firstStageGoal(), hold)
          && !hold.equals(l.firstStageGoal())) throw violation("FIRST_STAGE_GOAL");
    } else if (!tried.contains(l.firstStageGoal())
        && (walking || !ratio.contains(l.firstStageGoal()))) throw violation("FIRST_STAGE_GOAL");
  }

  /**
   * 근거 거리·시간의 VDOT로 여정 고정값을 환산한 늘리기·줄이기 1단계 후보. ratio가 1보다 작으면 시간 고정 거리에 곱하고 거리 고정 기록을 나눈다. 세계 기록
   * 기준에 닿으면 그 상한으로 자른다(research §9 마지막 문장). 계산할 수 없으면 빈 목록이다.
   */
  private static List<Goal> scoredFirstGoals(
      StageLadderCreate l, double distanceMeters, double durationMs, double ratio) {
    if (!(distanceMeters > 0) || !(durationMs > 0)) return List.of();
    JourneyKind kind = l.axis() == Axis.DURATION ? JourneyKind.EXTEND : JourneyKind.REDUCE;
    double vdot = Vdot.of(distanceMeters, durationMs);
    if (!(vdot > 0)) return List.of();
    Goal goal;
    if (kind == JourneyKind.EXTEND) {
      double distance =
          JourneyLadder.floorTo(
              Vdot.distanceFor(vdot, l.fixedDurationMs()) * ratio,
              JourneyLadder.DISTANCE_ROUNDING_METERS);
      if (!(distance > 0)) return List.of();
      goal = new Goal(Axis.DURATION, l.fixedDurationMs(), distance, null, null, null);
    } else {
      long record =
          (long)
              JourneyLadder.ceilTo(
                  Vdot.durationFor(vdot, l.targetDistanceMeters()) / ratio,
                  JourneyLadder.TIME_ROUNDING_MS);
      goal = new Goal(Axis.DISTANCE, null, l.targetDistanceMeters(), record, null, null);
    }
    Goal limit = JourneyLadder.scoredLimit(kind, l.fixedDurationMs(), l.targetDistanceMeters());
    return List.of(JourneyLadder.isHarderOrEqual(kind, goal, limit) ? limit : goal);
  }

  /** 버티기 1단계 = 최대 연속 값 × 0.9(시간 1초·거리 10m 내림). 고정값을 넘으면 고정값이다. */
  private static Goal holdFirstGoal(StageLadderCreate l, double distanceMeters, double durationMs) {
    if (l.axis() == Axis.DURATION) {
      long value =
          (long)
              JourneyLadder.floorTo(durationMs * FIRST_STAGE_RATIO, JourneyLadder.TIME_ROUNDING_MS);
      return new Goal(Axis.DURATION, Math.min(value, l.fixedDurationMs()), null, null, null, null);
    }
    double value =
        JourneyLadder.floorTo(
            distanceMeters * FIRST_STAGE_RATIO, JourneyLadder.DISTANCE_ROUNDING_METERS);
    return new Goal(
        Axis.DISTANCE, null, Math.min(value, l.targetDistanceMeters()), null, null, null);
  }

  /** 늘리기·줄이기 목표의 페이스(초/km). */
  private static double pace(Axis axis, Long fixedDurationMs, Double fixedDistance, Goal goal) {
    return axis == Axis.DURATION
        ? fixedDurationMs.doubleValue() / goal.distanceMeters()
        : goal.targetTimeMs().doubleValue() / fixedDistance;
  }

  public void guide(UUID user, WeeklyRunGuideUpsert value, boolean creating) {
    if (creating && !value.slotKinds().equals(StageRules.slots(value.weeklyFrequency())))
      throw violation("DEFAULT_SLOTS");
    var state = foundation.load(user);
    var initial =
        state.ladderReservations().values().stream()
            .filter(
                r ->
                    r.boundary() == LadderBoundary.INITIAL_SELECTION
                        && r.status() == LadderReservationStatus.APPLIED)
            .findFirst()
            .orElse(null);
    if (state.stage() == null || initial == null) throw violation("INITIAL_LADDER_REQUIRED");
    if (value.weekStart().isBefore(initial.appliedWeek()))
      throw violation("BEFORE_FIRST_COUNTING_WEEK");
    for (UUID id : value.recognizedRunIds()) {
      RunData r = run(user, id);
      if (r == null) {
        boolean foreign =
            Boolean.TRUE.equals(
                jdbc.queryForObject(
                    "SELECT EXISTS(SELECT 1 FROM runs WHERE id=? AND user_id<>?)",
                    Boolean.class,
                    id,
                    user));
        if (foreign) throw violation("RUN_ACCOUNT");
        throw new com.learnrun.shared.error.BusinessRuleException(
            "RUN_NOT_SYNCED", "러닝을 먼저 동기화해 주세요.", Map.of("runId", id.toString()));
      }
      if (r.start().kind() == RunKind.ASSESSMENT
          || !r.start().belongingWeek().equals(value.weekStart())
          || r.judgement() == null
          || !Boolean.TRUE.equals(r.judgement().stageRunRecognized()))
        throw violation("GUIDE_RUN_REFERENCE");
    }
  }

  public void foundation(UUID user, FoundationSnapshot before, FoundationPlan plan) {
    StageState s = plan.after().stage();
    if (s == null) return;
    var stored = store.ladder(user, s.ladderId());
    if (stored == null) throw violation("LADDER_NOT_SYNCED");
    var l = stored.value();
    var step = StageRules.step(l, s.currentStageNumber());
    if (step == null
        || s.axis() != l.axis()
        || s.firstStageNumber() != l.firstStageNumber()
        || !s.firstStageGoal().equals(l.firstStageGoal())
        || !s.maintenanceGoal().equals(step.maintenanceGoal())
        || !Objects.equals(s.challengeGoal(), step.challengeGoal())
        || !s.targetPace().equals(step.paceRange())
        || (!StageRules.legacy(l)
            && (!l.journeyId().equals(s.journeyId()) || l.kind() != s.journeyKind())))
      throw violation("STAGE_LADDER_VALUES");
    if (!StageRules.legacy(l)) journeyHead(l, plan.after().journeys().get(l.journeyId()));
    for (var r : plan.after().ladderReservations().values()) {
      if (r.status() != LadderReservationStatus.APPLIED
          || !s.ladderId().equals(r.appliedLadderId())) continue;
      if (!r.id().equals(l.ladderReservationId())
          || !r.measurementId().equals(l.basisMeasurementId())
          || !r.selectedFirstGoal().equals(l.firstStageGoal())
          || !r.appliedAt().equals(l.appliedAt())
          || !Objects.equals(r.startStageNumber(), l.firstStageNumber()))
        throw violation("APPLIED_RESERVATION_BINDING");
    }
    if (before.stage() == null || !before.stage().ladderId().equals(s.ladderId())) {
      if (l.source() == StageLadderCreate.Source.FIRST_ASSESSMENT
          || l.source() == StageLadderCreate.Source.REASSESSMENT) {
        var r = plan.after().ladderReservations().get(l.ladderReservationId());
        boolean appliedHere =
            java.util.stream.Stream.concat(
                    plan.reservationInserts().stream(), plan.reservationUpdates().stream())
                .anyMatch(it -> it.id().equals(l.ladderReservationId()) && it.equals(r));
        if (!appliedHere
            || r == null
            || r.status() != LadderReservationStatus.APPLIED
            || !Objects.equals(r.appliedLadderId(), l.id())
            || !Objects.equals(r.measurementId(), l.basisMeasurementId())
            || !Objects.equals(r.selectedFirstGoal(), l.firstStageGoal())
            || !Objects.equals(r.appliedAt(), l.appliedAt())
            || !Objects.equals(r.startStageNumber(), l.firstStageNumber()))
          throw violation("APPLIED_RESERVATION_BINDING");
      }
      // 새 여정은 항상 스테이지 1에서 시작한다(FR-034). 이어 붙인 번호는 stage-1.x 사다리에만 남는다.
      int expected =
          !StageRules.legacy(l) || before.stage() == null
              ? 1
              : before.stage().currentStageNumber() + 1;
      if (l.firstStageNumber() != expected
          || s.currentStageNumber() != expected
          || !s.reachedAt().equals(l.appliedAt())) throw violation("BINDING_NUMBER");
      if ((l.source() == StageLadderCreate.Source.FIRST_ASSESSMENT
              || l.source() == StageLadderCreate.Source.REASSESSMENT
              || l.source() == StageLadderCreate.Source.LEGACY_RESET)
          && !s.assessmentId().equals(l.basisMeasurementId()))
        throw violation("BINDING_ASSESSMENT");
      if (l.source() == StageLadderCreate.Source.GOAL_CHANGE
          || l.source() == StageLadderCreate.Source.NEXT_JOURNEY) {
        boolean goalChange = l.source() == StageLadderCreate.Source.GOAL_CHANGE;
        boolean history =
            plan.historyInserts().stream()
                .anyMatch(
                    h ->
                        h.newLadderId().equals(l.id())
                            && h.reason().name().equals(l.source().name())
                            && (goalChange
                                ? Objects.equals(
                                        h.goalChangeReservationId(), l.goalChangeReservationId())
                                    && Objects.equals(h.profileChangeId(), l.profileChangeId())
                                : l.basisRunId() == null
                                    || l.basisRunId().equals(h.referenceRunId()))
                            && h.newGoal().equals(l.firstStageGoal())
                            && h.appliedAt().equals(l.appliedAt()));
        if (!history) throw violation(goalChange ? "GOAL_CHANGE_HISTORY" : "NEXT_JOURNEY_HISTORY");
      }
    } else if (s.currentStageNumber() > before.stage().currentStageNumber()) {
      var matches =
          jdbc.queryForList(
              """
              SELECT id FROM runs WHERE user_id=? AND kind='CHALLENGE' AND judgement_status='PASSED'
              AND judgement->>'promotionApplied'='true' AND start_snapshot->>'ladderId'=?
              AND start_snapshot->>'challengeStageNumber'=?
              AND judgement->>'finalizedAt' IS NOT NULL
              """,
              UUID.class,
              user,
              s.ladderId().toString(),
              Integer.toString(s.currentStageNumber()));
      // 대상이 이전 현재보다 높기만 하면 된다. 출발 뒤 다른 승급이 먼저 반영돼
      // 출발 당시 현재가 이전 현재보다 낮아도 늦은 통과로 받는다(2026-11-05).
      int previous = before.stage().currentStageNumber();
      boolean valid =
          matches.stream()
              .map(id -> run(user, id))
              .anyMatch(
                  r ->
                      canonicalPromotion(l, r.start())
                          && r.start().currentStageNumber() <= previous
                          && r.judgement().finalizedAt().equals(s.reachedAt())
                          && Boolean.TRUE.equals(StageRules.completed(r.start(), r.tracking()))
                          && r.report() != null
                          && Boolean.TRUE.equals(r.report().passed()));
      if (!valid) throw violation("PROMOTION_EVIDENCE");
    }
  }

  public void judgement(
      UUID user,
      UUID id,
      RunStart start,
      Tracking tracking,
      Report report,
      Judgement before,
      Judgement after) {
    Boolean completed = StageRules.completed(start, tracking);
    if (after.stageRunRecognized() != null
        && !Objects.equals(after.stageRunRecognized(), completed))
      throw violation("JUDGEMENT_EVIDENCE");
    if (after.status() == JudgementStatus.PENDING) return;
    var expected = StageRules.status(start.kind(), completed, report);
    if (expected == JudgementStatus.PENDING || after.status() != expected)
      throw violation("JUDGEMENT_EVIDENCE");
    if (expected == JudgementStatus.PASSED && start.journeyKind() == JourneyKind.EXTEND)
      fixedTimeDistance(start, tracking, report);
    if (!after.promotionApplied()) return;
    var snapshot = foundation.load(user);
    var stored = start.ladderId() == null ? null : store.ladder(user, start.ladderId());
    if (stored != null
        && (before == null || before.status() == JudgementStatus.PENDING)
        && expected == JudgementStatus.PASSED
        && Boolean.TRUE.equals(completed)
        && (historicalSelection(user, stored.value(), snapshot, start)
            || historicalDescendant(user, stored.value(), snapshot, start))) return;
    if (stored != null
        && (before == null || before.status() == JudgementStatus.PENDING)
        && expected == JudgementStatus.PASSED
        && Boolean.TRUE.equals(completed)
        && canonicalPromotion(stored.value(), start)
        && !start.startedAt().isBefore(stored.value().appliedAt())
        && snapshot.ladderHistory().values().stream()
            .anyMatch(
                h ->
                    h.previousLadderId().equals(start.ladderId())
                        && start.currentStageNumber() <= h.previousLastStageNumber()
                        && !start.startedAt().isAfter(h.appliedAt()))) return;
    var s = snapshot.stage();
    // 별개 기기가 같은 대상을 이미 통과했어도 확정 결과는 보존한다.
    // 현재 진도를 넘는 판정은 아래 검증을 거쳐 출발 당시 현재와 달라도 대상까지 올린다.
    if (stored != null
        && s != null
        && (before == null || before.status() == JudgementStatus.PENDING)
        && expected == JudgementStatus.PASSED
        && Boolean.TRUE.equals(completed)
        && canonicalPromotion(stored.value(), start)
        && sameJourney(start, s)
        && start.challengeStageNumber() <= s.currentStageNumber()) return;
    if (s == null
        || !sameJourney(start, s)
        || !StageRules.promotes(
            start.kind(),
            expected,
            true,
            s.currentStageNumber(),
            start.currentStageNumber(),
            start.challengeStageNumber())) throw violation("PROMOTION_TARGET");
    var l = store.ladder(user, s.ladderId());
    if (l == null) throw violation("LADDER_NOT_SYNCED");
    if (!canonicalPromotion(l.value(), start)) throw violation("PROMOTION_SNAPSHOT");
  }

  /** 시작 목표가 canonical 사다리와 일치하는 판정만 현재 진도의 근거로 쓴다. */
  private boolean canonicalPromotion(StageLadderCreate ladder, RunStart start) {
    if (start.kind() != RunKind.CHALLENGE
        || start.currentStageNumber() == null
        || start.challengeStageNumber() == null
        || start.challengeStageNumber() <= start.currentStageNumber()
        || start.currentStageNumber() < ladder.firstStageNumber()
        || start.challengeStageNumber() > ladder.maxStageNumber()) return false;
    // 도전 대상은 current + 1에 묶지 않고 출발 시 고른 높은 스테이지다(2026-11-05).
    var target =
        StageRules.select(
            ladder,
            start.currentStageNumber(),
            RunKind.CHALLENGE,
            null,
            start.challengeStageNumber());
    return start.axis() == target.axis()
        && StageRules.sameJourney(ladder, start)
        && (StageRules.legacy(ladder) || start.journeyKind() == ladder.kind())
        && Objects.equals(start.targetDistanceMeters(), target.targetDistanceMeters())
        && Objects.equals(start.selectedStageNumber(), start.currentStageNumber())
        && Objects.equals(start.challengeGoal(), target.goal())
        && Objects.equals(start.targetPace(), target.paceRange())
        && start.goalSnapshot().kind() == GoalSnapshotKind.STAGE
        && Objects.equals(start.goalSnapshot().ladderId(), ladder.id())
        && Objects.equals(start.goalSnapshot().stageNumber(), start.challengeStageNumber())
        && Objects.equals(start.goalSnapshot().goal(), target.goal());
  }

  /** 교체 전의 비정규 선택 통과로 번호가 달랐던 시작 조건은 실제 이전 통과로 입증한다. */
  private boolean historicalDescendant(
      UUID user, StageLadderCreate canonical, FoundationSnapshot state, RunStart start) {
    // 여정은 번호를 이어 붙이지 않으므로 stage-1.x 사다리에서만 따진다.
    if (!StageRules.legacy(canonical)
        || canonicalPromotion(canonical, start)
        || start.startedAt().isBefore(canonical.appliedAt())) return false;
    for (var history : state.ladderHistory().values()) {
      if (!history.newLadderId().equals(canonical.id())
          || history.newStartStageNumber() != canonical.firstStageNumber()) continue;
      var predecessor = store.ladder(user, history.previousLadderId());
      if (predecessor == null) continue;
      var claims =
          jdbc.queryForList(
              """
              SELECT id FROM runs WHERE user_id=? AND kind='CHALLENGE' AND judgement_status='PASSED'
              AND judgement->>'promotionApplied'='true' AND start_snapshot->>'ladderId'=?
              AND CAST(judgement->>'finalizedAt' AS timestamptz)<=?
              """,
              UUID.class,
              user,
              history.previousLadderId().toString(),
              canonical.appliedAt().atOffset(java.time.ZoneOffset.UTC));
      for (var id : claims) {
        var claim = run(user, id);
        if (!historicalSelection(user, predecessor.value(), state, claim.start())
            || !Boolean.TRUE.equals(StageRules.completed(claim.start(), claim.tracking()))
            || claim.report() == null
            || !Boolean.TRUE.equals(claim.report().passed())
            || claim.start().challengeStageNumber() == null
            || claim.start().challengeStageNumber() == Integer.MAX_VALUE) continue;
        int first = claim.start().challengeStageNumber() + 1;
        if (first <= canonical.firstStageNumber()) continue;
        var alternative =
            canonical
                .withFirstStageNumber(first)
                .withMaxStageNumber(StageRules.maximum(canonical.firstStageGoal(), first));
        if (!canonicalPromotion(alternative, start)) continue;
        if (start.currentStageNumber() == first) return true;
        var prior =
            jdbc.queryForList(
                """
                SELECT id FROM runs WHERE user_id=? AND kind='CHALLENGE' AND judgement_status='PASSED'
                AND judgement->>'promotionApplied'='true' AND start_snapshot->>'ladderId'=?
                AND start_snapshot->>'challengeStageNumber'=?
                AND CAST(judgement->>'finalizedAt' AS timestamptz)<=?
                """,
                UUID.class,
                user,
                canonical.id().toString(),
                start.currentStageNumber().toString(),
                start.startedAt().atOffset(java.time.ZoneOffset.UTC));
        if (prior.stream()
            .map(previous -> run(user, previous))
            .anyMatch(previous -> canonicalPromotion(alternative, previous.start()))) return true;
      }
    }
    return false;
  }

  /** 같은 측정 예약에서 고를 수 있었던 다른 강도의 확정 결과는 보존하되 승급 근거에서 제외한다. */
  private boolean historicalSelection(
      UUID user, StageLadderCreate canonical, FoundationSnapshot state, RunStart start) {
    // 측정 뒤 강도 선택지는 stage-1.x 사다리에만 있었다(stage-2.0.0은 선택지 없음, FR-008).
    if (!StageRules.legacy(canonical)
        || canonical.source() == StageLadderCreate.Source.GOAL_CHANGE
        || canonicalPromotion(canonical, start)) return false;
    var reservation = state.ladderReservations().get(canonical.ladderReservationId());
    var measurement = state.measurements().get(canonical.basisMeasurementId());
    if (reservation == null
        || measurement == null
        || !measurement.valid()
        || reservation.status() != LadderReservationStatus.APPLIED
        || !Objects.equals(reservation.appliedLadderId(), canonical.id())
        || !reservation.measurementId().equals(measurement.id())
        || reservation.axis() != canonical.axis()
        || !Objects.equals(reservation.startStageNumber(), canonical.firstStageNumber())
        || !Objects.equals(reservation.selectedFirstGoal(), canonical.firstStageGoal())
        || !Objects.equals(reservation.appliedAt(), canonical.appliedAt())) return false;
    var recommended = reservation.recommendedFirstGoal();
    var easier =
        StageRules.clamp(
            switch (canonical.axis()) {
              case DURATION -> recommended.withDurationMs(recommended.durationMs() - 120000);
              case DISTANCE -> recommended.withDistanceMeters(recommended.distanceMeters() - 300);
              case RECORD ->
                  recommended.withTargetTimeMs(Math.addExact(recommended.targetTimeMs(), 60000));
              case WEIGHT -> throw violation("STAGE_AXIS");
            });
    // 003 LadderRecommender.easier: 범위 → 표시 단위 → 범위.
    easier =
        StageRules.clamp(
            switch (canonical.axis()) {
              case DURATION ->
                  easier.withDurationMs(Math.floorDiv(easier.durationMs(), 60000) * 60000);
              case DISTANCE ->
                  easier.withDistanceMeters(Math.floor(easier.distanceMeters() / 10) * 10);
              case RECORD ->
                  easier.withTargetTimeMs((long) Math.ceil(easier.targetTimeMs() / 1000.0) * 1000);
              case WEIGHT -> throw violation("STAGE_AXIS");
            });
    if (!List.of(recommended, easier).contains(canonical.firstStageGoal())) return false;
    for (var goal : List.of(recommended, easier)) {
      if (goal.equals(canonical.firstStageGoal())) continue;
      var alternative =
          canonical
              .withFirstStageGoal(goal)
              .withMaxStageNumber(StageRules.maximum(goal, canonical.firstStageNumber()));
      if (!canonicalPromotion(alternative, start)) continue;
      if (start.currentStageNumber() == alternative.firstStageNumber()) return true;
      // 높은 단계는 이미 저장된 같은 선택의 직전 통과 기록으로만 이어진다.
      var previous =
          jdbc.queryForList(
              """
              SELECT id FROM runs WHERE user_id=? AND kind='CHALLENGE' AND judgement_status='PASSED'
              AND judgement->>'promotionApplied'='true' AND start_snapshot->>'ladderId'=?
              AND start_snapshot->>'challengeStageNumber'=?
              AND CAST(judgement->>'finalizedAt' AS timestamptz)<=?
              """,
              UUID.class,
              user,
              canonical.id().toString(),
              start.currentStageNumber().toString(),
              start.startedAt().atOffset(java.time.ZoneOffset.UTC));
      if (previous.stream()
          .map(id -> run(user, id))
          .anyMatch(r -> canonicalPromotion(alternative, r.start()))) return true;
    }
    return false;
  }

  /** 같은 여정인지. 여정 상태는 journeyId로, stage-1.x 상태는 사다리 id로 본다. */
  private static boolean sameJourney(RunStart start, StageState s) {
    return s.journeyId() != null
        ? Objects.equals(start.journeyId(), s.journeyId())
        : Objects.equals(start.ladderId(), s.ladderId());
  }

  /** 001 Journey 머리 값이 사다리의 종류·축·고정값·여정 목표·단계 수와 같아야 한다(data-model 1절). */
  private static void journeyHead(StageLadderCreate l, Journey journey) {
    if (journey == null
        || !journey.ladderId().equals(l.id())
        || journey.kind() != l.kind()
        || journey.axis() != l.axis()
        || journey.stageCount() != l.maxStageNumber()
        || !journey.finalGoal().equals(l.journeyGoal())
        || (l.axis() == Axis.DURATION
            ? !Objects.equals(journey.fixedGoal().durationMs(), l.fixedDurationMs())
            : !Objects.equals(journey.fixedGoal().distanceMeters(), l.targetDistanceMeters())))
      throw violation("JOURNEY_LADDER_VALUES");
  }

  /**
   * 늘리기 통과는 고정 시간 안 거리가 목표 거리 이상이고 그 값이 tracking과 맞아야 한다(FR-037, research §11). 고정 시간은 시작 목표의
   * durationMs이고, 그 시간에 닿은 시각은 출발과 종료 사이, 거리는 전체 거리 이하다.
   */
  private static void fixedTimeDistance(RunStart start, Tracking tracking, Report report) {
    Goal goal = start.goalSnapshot() == null ? null : start.goalSnapshot().goal();
    var f = report == null ? null : report.fixedTimeDistanceMeasurement();
    if (goal == null
        || goal.durationMs() == null
        || goal.distanceMeters() == null
        || f == null
        || f.fixedDurationMs() != goal.durationMs()
        || f.distanceMeters() < goal.distanceMeters()
        || f.distanceMeters() > tracking.distanceMeters() + Vdot.TOLERANCE
        || f.reachedAt().isBefore(start.startedAt())
        || (tracking.endedAt() != null && f.reachedAt().isAfter(tracking.endedAt())))
      throw violation("FIXED_TIME_DISTANCE");
  }

  private record RunData(RunStart start, Tracking tracking, Report report, Judgement judgement) {}

  private RunData run(UUID user, UUID id) {
    var rows =
        jdbc.query(
            "SELECT start_snapshot,tracking,report,judgement FROM runs WHERE user_id=? AND id=?",
            (rs, n) ->
                new RunData(
                    store.read(rs.getString(1), RunStart.class),
                    store.read(rs.getString(2), Tracking.class),
                    store.read(rs.getString(3), Report.class),
                    store.read(rs.getString(4), Judgement.class)),
            user,
            id);
    return rows.isEmpty() ? null : rows.get(0);
  }
}
