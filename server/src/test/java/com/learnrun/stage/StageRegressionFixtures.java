package com.learnrun.stage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.*;
import com.learnrun.shared.model.*;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.rule.*;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** 001 전이·revision 회귀 테스트에서 쓰는 실제 004 저장 선행조건. API bootstrap은 StageSyncIntegrationTest가 검증한다. */
public final class StageRegressionFixtures {
  private StageRegressionFixtures() {}

  public static LadderReservation awaiting(UUID measurement, LadderBoundary boundary) {
    return FoundationSamples.awaiting(measurement, boundary)
        .withRecommendedFirstGoal(FoundationSamples.FIRST_GOAL);
  }

  public static StageLadderCreate seedLadder(
      JdbcTemplate jdbc,
      ObjectMapper mapper,
      UUID user,
      MeasurementResult measurement,
      LadderReservation reservation,
      UUID id,
      int first,
      Instant appliedAt) {
    var foundation = new FoundationRepository(jdbc, mapper);
    var before = foundation.load(user);
    if (!before.measurements().containsKey(measurement.id()))
      foundation.insertMeasurement(user, measurement, 0, appliedAt);
    if (!before.ladderReservations().containsKey(reservation.id()))
      foundation.upsertReservation(user, reservation, 0, appliedAt);
    var goal = reservation.recommendedFirstGoal();
    var ladder =
        new StageLadderCreate(
            id,
            null,
            null,
            goal.axis(),
            null,
            null,
            goal.axis() == Axis.RECORD ? goal.distanceMeters() : null,
            null,
            null,
            null,
            false,
            first == 1
                ? StageLadderCreate.Source.FIRST_ASSESSMENT
                : StageLadderCreate.Source.REASSESSMENT,
            null,
            reservation.id(),
            null,
            null,
            null,
            measurement.runId(),
            measurement.id(),
            first,
            goal,
            null,
            null,
            reservation.recommendedPace(),
            StageRules.maximum(goal, first),
            StageRules.LEGACY_VERSION,
            appliedAt,
            appliedAt);
    new StageStore(jdbc, mapper).insert(user, ladder, appliedAt);
    return ladder;
  }

  public static StageState state(StageLadderCreate ladder, UUID measurement) {
    var step = StageRules.step(ladder, ladder.firstStageNumber());
    return new StageState(
        step.stageNumber(),
        ladder.appliedAt(),
        ladder.axis(),
        step.maintenanceGoal(),
        step.challengeGoal(),
        step.paceRange(),
        ladder.id(),
        ladder.firstStageNumber(),
        ladder.firstStageGoal(),
        measurement,
        0,
        FoundationSamples.MONDAY);
  }

  public static RunStart activeChallenge(
      JdbcTemplate jdbc, ObjectMapper mapper, UUID user, UUID assessmentRun) {
    var at = RunSamples.STARTED_AT.minusSeconds(60);
    var goal = new Goal(Axis.DURATION, 60000L, null, null, null, null);
    var measurement =
        FoundationSamples.measurement(assessmentRun)
            .withAxis(Axis.DURATION)
            .withGoal(goal)
            .withEstimatedTargetTimeMs(null)
            .withMeasuredAt(at.minusSeconds(60));
    var reservation =
        FoundationSamples.awaiting(measurement.id())
            .withAxis(Axis.DURATION)
            .withGoal(goal)
            .withRecommendedFirstGoal(goal);
    var id = StageIds.ladder(user, reservation.id());
    var ladder = seedLadder(jdbc, mapper, user, measurement, reservation, id, 1, at);
    var foundation = new FoundationRepository(jdbc, mapper);
    foundation.upsertReservation(
        user, FoundationSamples.applied(reservation, id, 1, at).withSelectedAt(at), 0, at);
    foundation.upsertStage(user, state(ladder, measurement.id()), 0, at);
    var target = StageRules.select(ladder, 1, RunKind.CHALLENGE, null);
    return RunSamples.start(RunKind.CHALLENGE)
        .withAxis(Axis.DURATION)
        .withTargetDistanceMeters(null)
        .withLadderId(id)
        .withCurrentStageNumber(1)
        .withSelectedStageNumber(1)
        .withChallengeStageNumber(2)
        .withChallengeGoal(target.goal())
        .withTargetPace(target.paceRange())
        .withGoalSnapshot(
            new GoalSnapshot(GoalSnapshotKind.STAGE, target.goal(), id, 2, null, null));
  }

  public static Tracking completedTracking(Instant end) {
    return new Tracking(
        end,
        1_800_000,
        1_790_000,
        1_790_000L,
        null,
        5000,
        358.0,
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        null,
        List.of(),
        List.of(),
        null,
        List.of(),
        List.of(),
        TrackingEndReason.USER,
        List.of(),
        true,
        end.minusSeconds(10),
        true,
        "006-1",
        null,
        null);
  }
}
