package com.learnrun.stage.rule;

import static com.learnrun.stage.rule.StageRules.violation;

import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.*;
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
  private final StageStore store;
  private final FoundationRepository foundation;
  private final JdbcTemplate jdbc;

  public void ladder(UUID user, StageLadderCreate l) {
    if (!StageRules.VERSION.equals(l.ruleVersion())
        || !l.firstStageGoal().equals(StageRules.clamp(l.firstStageGoal()))
        || l.maxStageNumber() != StageRules.maximum(l.firstStageGoal(), l.firstStageNumber()))
      throw violation("RULE_VERSION_OR_MAXIMUM");
    if (l.axis() == Axis.RECORD
        ? l.targetDistanceMeters() == null
            || !Double.isFinite(l.targetDistanceMeters())
            || l.targetDistanceMeters() <= 0
            || !Objects.equals(l.targetDistanceMeters(), l.firstStageGoal().distanceMeters())
        : l.targetDistanceMeters() != null) throw violation("TARGET_DISTANCE");
    var state = foundation.load(user);
    var previous = state.stage();
    UUID basis =
        l.source() == StageLadderCreate.Source.GOAL_CHANGE
            ? l.goalChangeReservationId() != null
                ? l.goalChangeReservationId()
                : l.profileChangeId()
            : l.ladderReservationId();
    if (basis == null || !StageIds.ladder(user, basis).equals(l.id())) throw violation("LADDER_ID");
    if (l.source() == StageLadderCreate.Source.FIRST_ASSESSMENT) {
      if (l.firstStageNumber() != 1 || previous != null) throw violation("INITIAL_NUMBER");
    } else if (previous == null
        || (long) l.firstStageNumber() != (long) previous.currentStageNumber() + 1)
      throw violation("REPLACEMENT_NUMBER");
    if (l.source() != StageLadderCreate.Source.GOAL_CHANGE) {
      if (l.ladderReservationId() == null
          || l.goalChangeReservationId() != null
          || l.profileChangeId() != null
          || l.basisMeasurementId() == null) throw violation("LADDER_BASIS");
      LadderReservation r = state.ladderReservations().get(l.ladderReservationId());
      MeasurementResult m = state.measurements().get(l.basisMeasurementId());
      if (r == null
          || m == null
          || !r.measurementId().equals(m.id())
          || !m.valid()
          || r.axis() != l.axis()
          || (l.basisRunId() != null && !m.runId().equals(l.basisRunId()))
          || (l.source() == StageLadderCreate.Source.FIRST_ASSESSMENT
              ? r.boundary() != LadderBoundary.INITIAL_SELECTION
              : r.boundary() != LadderBoundary.NEXT_STAGE_RUN)
          || r.status() == LadderReservationStatus.CANCELLED
          || r.status() == LadderReservationStatus.KEPT) throw violation("RESERVATION_REFERENCE");
      if (r.selectedFirstGoal() != null && !r.selectedFirstGoal().equals(l.firstStageGoal()))
        throw violation("SELECTED_GOAL");
      if (r.selectedAt() != null && r.selectedAt().isAfter(l.appliedAt()))
        throw violation("SELECTION_TIMESTAMPS");
      if (!r.recommendedPace().equals(l.firstPaceRange())) throw violation("SELECTED_PACE");
    } else {
      if (l.ladderReservationId() != null
          || (l.goalChangeReservationId() == null) == (l.profileChangeId() == null)
          || l.basisRunId() == null) throw violation("GOAL_CHANGE_BASIS");
      if (l.profileChangeId() != null
          && (l.appliedProfileGoal() == null
              || previous == null
              || !StageIds.profileChange(previous.ladderId(), l.appliedProfileGoal())
                  .equals(l.profileChangeId()))) throw violation("PROFILE_CHANGE_ID");
      if (l.profileChangeId() != null) {
        var profiles =
            jdbc.query(
                "SELECT axis,goal,target_distance_meters FROM user_profiles WHERE user_id=?",
                (rs, n) ->
                    new StageLadderCreate.AppliedProfileGoal(
                        Axis.valueOf(rs.getString(1)),
                        store.read(rs.getString(2), com.learnrun.shared.model.Goal.class),
                        (Double) rs.getObject(3)),
                user);
        if (profiles.isEmpty() || !profiles.get(0).equals(l.appliedProfileGoal()))
          throw violation("PROFILE_GOAL_SNAPSHOT");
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
            && !l.axis().name().equals(change.newValue().asText()))
          throw violation("GOAL_CHANGE_AXIS");
        if (change.field() == GoalChangeField.GOAL) {
          var changed =
              store.read(change.newValue().toString(), com.learnrun.shared.model.Goal.class);
          if (changed.axis() != l.axis()
              || (l.appliedProfileGoal() != null && !changed.equals(l.appliedProfileGoal().goal())))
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
      checkGoalChangeBasis(user, l, state, run);
    }
    if (l.createdAt().isAfter(l.appliedAt())) throw violation("LADDER_TIMESTAMPS");
  }

  private void checkGoalChangeBasis(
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
    if (run.tracking() == null
        || run.tracking().endedAt() == null
        || run.tracking().endedAt().isAfter(l.appliedAt())) throw violation("BASIS_TRACKING");
    var t = run.tracking();
    Double pace = t.averagePaceSecPerKm();
    if (pace == null && measurement != null) pace = measurement.comfortablePaceSecPerKm();
    if (pace == null || !Double.isFinite(pace) || pace <= 0) throw violation("BASIS_PACE");
    var goal =
        switch (l.axis()) {
          case DURATION -> l.firstStageGoal().withDurationMs(t.movingMs());
          case DISTANCE -> l.firstStageGoal().withDistanceMeters(t.distanceMeters());
          case RECORD -> {
            var actual = run.report() == null ? null : run.report().targetDistanceMeasurement();
            double estimate = pace * l.targetDistanceMeters();
            if (actual == null
                || !Objects.equals(actual.targetDistanceMeters(), l.targetDistanceMeters())) {
              if (!Double.isFinite(estimate) || estimate >= Long.MAX_VALUE)
                throw violation("BASIS_TIME_OVERFLOW");
            }
            long time =
                actual != null
                        && Objects.equals(actual.targetDistanceMeters(), l.targetDistanceMeters())
                    ? actual.movingMs()
                    : Math.round(estimate);
            yield l.firstStageGoal().withTargetTimeMs(time);
          }
          case WEIGHT -> throw violation("STAGE_AXIS");
        };
    if (!StageRules.clamp(goal).equals(l.firstStageGoal())
        || !new com.learnrun.shared.model.PaceRange(
                Math.max(1, pace - 15), Math.max(Math.max(1, pace - 15), pace + 15))
            .equals(l.firstPaceRange())) throw violation("GOAL_CHANGE_ACTUAL_VALUES");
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
            "RUN_NOT_SYNCED", "달리기를 먼저 동기화해 주세요.", Map.of("runId", id.toString()));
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
        || !s.targetPace().equals(step.paceRange())) throw violation("STAGE_LADDER_VALUES");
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
      if (l.source() != StageLadderCreate.Source.GOAL_CHANGE) {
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
      int expected = before.stage() == null ? 1 : before.stage().currentStageNumber() + 1;
      if (l.firstStageNumber() != expected
          || s.currentStageNumber() != expected
          || !s.reachedAt().equals(l.appliedAt())) throw violation("BINDING_NUMBER");
      if (l.source() != StageLadderCreate.Source.GOAL_CHANGE
          && !s.assessmentId().equals(l.basisMeasurementId()))
        throw violation("BINDING_ASSESSMENT");
      if (l.source() == StageLadderCreate.Source.GOAL_CHANGE) {
        boolean history =
            plan.historyInserts().stream()
                .anyMatch(
                    h ->
                        h.newLadderId().equals(l.id())
                            && Objects.equals(
                                h.goalChangeReservationId(), l.goalChangeReservationId())
                            && Objects.equals(h.profileChangeId(), l.profileChangeId())
                            && h.newGoal().equals(l.firstStageGoal())
                            && h.appliedAt().equals(l.appliedAt()));
        if (!history) throw violation("GOAL_CHANGE_HISTORY");
      }
    } else if (s.currentStageNumber() > before.stage().currentStageNumber()) {
      var matches =
          jdbc.queryForList(
              """
              SELECT id FROM runs WHERE user_id=? AND kind='CHALLENGE' AND judgement_status='PASSED'
              AND judgement->>'promotionApplied'='true' AND start_snapshot->>'ladderId'=?
              AND start_snapshot->>'challengeStageNumber'=? AND start_snapshot->>'currentStageNumber'=?
              AND judgement->>'finalizedAt' IS NOT NULL
              """,
              UUID.class,
              user,
              s.ladderId().toString(),
              Integer.toString(s.currentStageNumber()),
              Integer.toString(before.stage().currentStageNumber()));
      boolean valid =
          matches.stream()
              .map(id -> run(user, id))
              .anyMatch(
                  r ->
                      r.judgement().finalizedAt().equals(s.reachedAt())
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
    if (!after.promotionApplied()) return;
    var s = foundation.load(user).stage();
    if (s == null
        || !Objects.equals(start.ladderId(), s.ladderId())
        || !StageRules.promotes(
            start.kind(),
            expected,
            true,
            s.currentStageNumber(),
            start.currentStageNumber(),
            start.challengeStageNumber())
        || (long) start.challengeStageNumber() != (long) s.currentStageNumber() + 1)
      throw violation("PROMOTION_TARGET");
    var l = store.ladder(user, s.ladderId());
    if (l == null) throw violation("LADDER_NOT_SYNCED");
    boolean claimed =
        Boolean.TRUE.equals(
            jdbc.queryForObject(
                """
                SELECT EXISTS(SELECT 1 FROM runs WHERE user_id=? AND id<>? AND kind='CHALLENGE'
                AND judgement->>'promotionApplied'='true' AND start_snapshot->>'ladderId'=?
                AND start_snapshot->>'challengeStageNumber'=?)
                """,
                Boolean.class,
                user,
                id,
                s.ladderId().toString(),
                Integer.toString(start.challengeStageNumber())));
    if (claimed) throw violation("PROMOTION_ALREADY_CLAIMED");
    var target =
        StageRules.select(l.value(), start.currentStageNumber(), RunKind.CHALLENGE, null, false);
    if (start.axis() != target.axis()
        || !Objects.equals(start.targetDistanceMeters(), target.targetDistanceMeters())
        || !Objects.equals(start.selectedStageNumber(), start.currentStageNumber())
        || !Objects.equals(start.challengeGoal(), target.goal())
        || !Objects.equals(start.targetPace(), target.paceRange())
        || start.goalSnapshot().kind() != GoalSnapshotKind.STAGE
        || !Objects.equals(start.goalSnapshot().ladderId(), s.ladderId())
        || !Objects.equals(start.goalSnapshot().stageNumber(), start.challengeStageNumber())
        || !Objects.equals(start.goalSnapshot().goal(), target.goal()))
      throw violation("PROMOTION_SNAPSHOT");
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
