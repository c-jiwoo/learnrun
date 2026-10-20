package com.learnrun.stage;

import com.fasterxml.jackson.databind.node.IntNode;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** 기반 상태 테스트 표본. 날짜는 2026-10 기준이고 10-12·10-19가 월요일이다. */
public final class FoundationSamples {
  public static final Goal RECORD_GOAL =
      new Goal(Axis.RECORD, null, 5000.0, 1_800_000L, null, null);
  public static final Goal FIRST_GOAL = new Goal(Axis.RECORD, null, 3000.0, null, null, null);
  public static final PaceRange PACE = new PaceRange(360.0, 420.0);
  public static final Instant MEASURED_AT = Instant.parse("2026-10-12T01:00:00Z");
  public static final Instant SELECTED_AT = Instant.parse("2026-10-12T02:00:00Z");
  public static final LocalDate MONDAY = LocalDate.parse("2026-10-12");
  public static final LocalDate NEXT_MONDAY = LocalDate.parse("2026-10-19");

  private FoundationSamples() {}

  public static MeasurementResult measurement(UUID runId) {
    return measurement(runId, MeasurementType.FIRST, 1_950_000L);
  }

  public static MeasurementResult measurement(
      UUID runId, MeasurementType type, @Nullable Long estimatedTargetTimeMs) {
    return new MeasurementResult(
        UUID.randomUUID(),
        runId,
        type,
        MeasurementConfiguration.COMFORTABLE,
        1_200_000,
        3200.0,
        390.0,
        MeasurementEndReason.USER,
        3,
        true,
        null,
        MEASURED_AT,
        Axis.RECORD,
        RECORD_GOAL,
        estimatedTargetTimeMs);
  }

  public static LadderReservation awaiting(UUID measurementId) {
    return awaiting(measurementId, LadderBoundary.INITIAL_SELECTION);
  }

  public static LadderReservation awaiting(UUID measurementId, LadderBoundary boundary) {
    return new LadderReservation(
        UUID.randomUUID(),
        measurementId,
        Axis.RECORD,
        RECORD_GOAL,
        FIRST_GOAL,
        "COMFORTABLE_PACE",
        PACE,
        null,
        null,
        null,
        boundary,
        LadderReservationStatus.AWAITING_SELECTION,
        null,
        null,
        null,
        null);
  }

  public static LadderReservation reserved(LadderReservation reservation) {
    return reservation
        .withChoice(LadderChoice.DEFAULT)
        .withSelectedFirstGoal(reservation.recommendedFirstGoal())
        .withSelectedAt(SELECTED_AT)
        .withStatus(LadderReservationStatus.RESERVED);
  }

  public static LadderReservation applied(LadderReservation reservation, UUID ladderId) {
    return applied(reservation, ladderId, 1, SELECTED_AT);
  }

  public static LadderReservation applied(
      LadderReservation reservation, UUID ladderId, int startStageNumber, Instant appliedAt) {
    return reservation
        .withChoice(LadderChoice.DEFAULT)
        .withSelectedFirstGoal(reservation.recommendedFirstGoal())
        .withSelectedAt(reservation.selectedAt() != null ? reservation.selectedAt() : SELECTED_AT)
        .withStatus(LadderReservationStatus.APPLIED)
        .withAppliedLadderId(ladderId)
        .withStartStageNumber(startStageNumber)
        .withAppliedAt(appliedAt)
        .withAppliedWeek(MONDAY);
  }

  public static StageState firstStage(UUID ladderId, UUID assessmentId) {
    return firstStage(ladderId, assessmentId, null);
  }

  public static StageState firstStage(
      UUID ladderId, UUID assessmentId, @Nullable Goal challengeGoal) {
    return new StageState(
        1,
        SELECTED_AT,
        Axis.RECORD,
        FIRST_GOAL,
        challengeGoal,
        PACE,
        ladderId,
        1,
        FIRST_GOAL,
        assessmentId,
        0,
        MONDAY);
  }

  public static GoalChange weeklyFrequencyChange() {
    return weeklyFrequencyChange(4);
  }

  /** 2026-10-14(수) 서울에서 주간 빈도 3→{@code newValue} 변경. 적용일은 10-19(월). */
  public static GoalChange weeklyFrequencyChange(int newValue) {
    return new GoalChange(
        UUID.randomUUID(),
        GoalChangeField.WEEKLY_FREQUENCY,
        new IntNode(3),
        new IntNode(newValue),
        Instant.parse("2026-10-14T03:00:00Z"),
        NEXT_MONDAY,
        "Asia/Seoul",
        GoalChangeStatus.PENDING,
        null,
        null);
  }

  /** 목록이 모두 빈 mutation. 필요한 목록은 {@code withXxx}로 채운다. */
  public static FoundationMutation mutation(long baseRevision) {
    return new FoundationMutation(
        UUID.randomUUID(), baseRevision, null, List.of(), List.of(), List.of(), List.of());
  }
}
