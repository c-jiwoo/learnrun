package com.learnrun.stage;

import static com.learnrun.stage.FoundationSamples.applied;
import static com.learnrun.stage.FoundationSamples.awaiting;
import static com.learnrun.stage.FoundationSamples.firstStage;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static com.learnrun.stage.FoundationSamples.reserved;
import static com.learnrun.stage.FoundationSamples.weeklyFrequencyChange;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.IntNode;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.model.Axis;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.lang.Nullable;

/** DB 없이 기반 상태 전이 규칙(data-model 3·4·9~11절)을 확인한다. */
class FoundationTransitionsTest {
  private final UUID assessmentRun = UUID.randomUUID();
  private final FakeReferences refs = new FakeReferences();

  {
    refs.runs.put(assessmentRun, RunKind.ASSESSMENT);
  }

  @Test
  @DisplayName("적용일은 변경 당시 시간대의 다음 주 월요일이고 월요일에 바꿔도 다음 월요일이다")
  void effectiveOnIsNextMonday() {
    ZoneId seoul = ZoneId.of("Asia/Seoul");
    assertEquals(
        LocalDate.parse("2026-10-19"),
        FoundationTransitions.effectiveOn(Instant.parse("2026-10-14T03:00:00Z"), seoul));
    // 서울 10-19(월) 08:00
    assertEquals(
        LocalDate.parse("2026-10-26"),
        FoundationTransitions.effectiveOn(Instant.parse("2026-10-18T23:00:00Z"), seoul));
    // UTC로는 일요일이지만 서울은 월요일
    assertEquals(
        LocalDate.parse("2026-10-19"),
        FoundationTransitions.effectiveOn(Instant.parse("2026-10-18T23:00:00Z"), ZoneId.of("UTC")));
  }

  @Test
  @DisplayName("적용일이 다음 주 월요일이 아니면 거절한다")
  void rejectsWrongEffectiveOn() {
    GoalChange change = weeklyFrequencyChange().withEffectiveOn(LocalDate.parse("2026-10-26"));

    assertReason(
        "EFFECTIVE_ON_MISMATCH",
        () -> plan(FoundationSnapshot.EMPTY, mutation(0).withGoalChanges(List.of(change))));
  }

  @Test
  @DisplayName("PENDING 예약은 APPLIED로 가고 profile 반영 대상이 된다")
  void appliesPendingChange() {
    GoalChange change = weeklyFrequencyChange();
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withGoalChanges(byId(GoalChange::id, change));
    GoalChange applied =
        change
            .withStatus(GoalChangeStatus.APPLIED)
            .withAppliedAt(Instant.parse("2026-10-18T15:00:00Z"));

    FoundationPlan plan = plan(before, mutation(1).withGoalChanges(List.of(applied)));

    assertEquals(List.of(applied), plan.goalChangeUpdates());
    assertEquals(List.of(applied), plan.appliedGoalChanges());
  }

  @Test
  @DisplayName("적용일 전 적용과 취소된 예약 재적용과 예약 내용 수정은 거절한다")
  void rejectsEarlyOrFinalOrEditedChanges() {
    GoalChange change = weeklyFrequencyChange();
    FoundationSnapshot pending =
        FoundationSnapshot.EMPTY.withGoalChanges(byId(GoalChange::id, change));
    GoalChange early =
        change
            .withStatus(GoalChangeStatus.APPLIED)
            .withAppliedAt(Instant.parse("2026-10-18T14:59:59Z"));
    assertReason(
        "APPLIED_TOO_EARLY", () -> plan(pending, mutation(1).withGoalChanges(List.of(early))));

    GoalChange edited = change.withNewValue(new IntNode(5));
    assertReason(
        "GOAL_CHANGE_IMMUTABLE", () -> plan(pending, mutation(1).withGoalChanges(List.of(edited))));

    GoalChange cancelled =
        change
            .withStatus(GoalChangeStatus.CANCELLED)
            .withCancelledAt(Instant.parse("2026-10-15T00:00:00Z"));
    FoundationSnapshot after =
        FoundationSnapshot.EMPTY.withGoalChanges(byId(GoalChange::id, cancelled));
    GoalChange reapplied =
        change
            .withStatus(GoalChangeStatus.APPLIED)
            .withAppliedAt(Instant.parse("2026-10-19T00:00:00Z"));
    assertReason(
        "GOAL_CHANGE_FINAL", () -> plan(after, mutation(2).withGoalChanges(List.of(reapplied))));
  }

  @Test
  @DisplayName("같은 항목의 대기 예약은 하나만 둔다")
  void keepsOnePendingPerField() {
    GoalChange first = weeklyFrequencyChange();
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withGoalChanges(byId(GoalChange::id, first));

    assertReason(
        "DUPLICATE_PENDING",
        () -> plan(before, mutation(1).withGoalChanges(List.of(weeklyFrequencyChange(5)))));

    GoalChange cancelled =
        first
            .withStatus(GoalChangeStatus.CANCELLED)
            .withCancelledAt(Instant.parse("2026-10-14T04:00:00Z"));
    FoundationPlan ok =
        plan(before, mutation(1).withGoalChanges(List.of(cancelled, weeklyFrequencyChange(5))));
    assertEquals(1, ok.goalChangeInserts().size());
  }

  @Test
  @DisplayName("측정 결과는 측정 run이 있어야 하고 만든 뒤 바꿀 수 없다")
  void measurementNeedsRunAndIsImmutable() {
    assertReason(
        "RUN_NOT_FOUND",
        () ->
            plan(
                FoundationSnapshot.EMPTY,
                mutation(0).withMeasurements(List.of(measurement(UUID.randomUUID())))));

    MeasurementResult m = measurement(assessmentRun);
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withMeasurements(byId(MeasurementResult::id, m));
    assertReason(
        "MEASUREMENT_IMMUTABLE",
        () -> plan(before, mutation(1).withMeasurements(List.of(m.withDistanceMeters(1.0)))));
    assertFalse(plan(before, mutation(1).withMeasurements(List.of(m))).hasChanges());
  }

  @Test
  @DisplayName("무효 측정과 다른 축 측정에는 예상 기록을 둘 수 없다")
  void estimateOnlyForValidRecord() {
    MeasurementResult invalid =
        measurement(assessmentRun)
            .withValid(false)
            .withPerceivedExertion(null)
            .withInvalidReason("TOO_SHORT");
    assertReason(
        "ESTIMATE_NOT_ALLOWED",
        () -> plan(FoundationSnapshot.EMPTY, mutation(0).withMeasurements(List.of(invalid))));
    FoundationPlan ok =
        plan(
            FoundationSnapshot.EMPTY,
            mutation(0).withMeasurements(List.of(invalid.withEstimatedTargetTimeMs(null))));
    assertNull(single(ok.measurementInserts()).estimatedTargetTimeMs());

    // 1.6.0: 거리 고정 측정은 예상 기록을 두고, 시간 고정 측정은 두지 않는다.
    MeasurementResult distance = measurement(assessmentRun);
    assertEquals(Axis.DISTANCE, distance.axis());
    assertEquals(
        1_950_000L,
        single(
                plan(FoundationSnapshot.EMPTY, mutation(0).withMeasurements(List.of(distance)))
                    .measurementInserts())
            .estimatedTargetTimeMs());
    MeasurementResult duration =
        distance.withAxis(Axis.DURATION).withGoal(FoundationSamples.DURATION_GOAL);
    assertReason(
        "ESTIMATE_NOT_ALLOWED",
        () -> plan(FoundationSnapshot.EMPTY, mutation(0).withMeasurements(List.of(duration))));
  }

  @Test
  @DisplayName("첫 사다리 적용은 첫 stage와 함께 와야 한다")
  void initialLadderNeedsFirstStage() {
    MeasurementResult m = measurement(assessmentRun);
    LadderReservation r = awaiting(m.id());
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withMeasurements(byId(MeasurementResult::id, m))
            .withLadderReservations(byId(LadderReservation::id, r));
    UUID ladderId = UUID.randomUUID();

    assertReason(
        "INITIAL_STAGE_MISMATCH",
        () -> plan(before, mutation(1).withLadderReservations(List.of(applied(r, ladderId)))));
    assertReason(
        "STAGE_CREATE", () -> plan(before, mutation(1).withStage(firstStage(ladderId, m.id()))));

    FoundationPlan ok =
        plan(
            before,
            mutation(1)
                .withStage(firstStage(ladderId, m.id()))
                .withLadderReservations(List.of(applied(r, ladderId))));
    assertTrue(ok.stageChanged());
    assertEquals(LadderReservationStatus.APPLIED, single(ok.reservationUpdates()).status());
  }

  @Test
  @DisplayName("판정된 도전 없이 승급하거나 단계를 내릴 수 없다")
  void promotionNeedsJudgedChallenge() {
    MeasurementResult m = measurement(assessmentRun);
    StageState stage = firstStage(UUID.randomUUID(), m.id());
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withStage(stage).withMeasurements(byId(MeasurementResult::id, m));
    Instant later = Instant.parse("2026-10-20T00:00:00Z");

    assertReason(
        "PROMOTION_NOT_JUDGED",
        () ->
            plan(
                before,
                mutation(1).withStage(stage.withCurrentStageNumber(2).withReachedAt(later))));
    // 여러 단계를 건너뛰는 승급도 새 현재 스테이지를 대상으로 한 판정이 없으면 받지 않는다.
    assertReason(
        "PROMOTION_NOT_JUDGED",
        () ->
            plan(
                before,
                mutation(1).withStage(stage.withCurrentStageNumber(3).withReachedAt(later))));

    refs.promoted.add(2);
    assertTrue(
        plan(before, mutation(1).withStage(stage.withCurrentStageNumber(2).withReachedAt(later)))
            .stageChanged());
    // 중간 스테이지 판정만으로는 더 높은 스테이지로 오를 수 없다.
    assertReason(
        "PROMOTION_NOT_JUDGED",
        () ->
            plan(
                before,
                mutation(1).withStage(stage.withCurrentStageNumber(3).withReachedAt(later))));
    // 주간 횟수처럼 단계와 무관한 값은 자유롭게 바뀐다.
    assertTrue(
        plan(before, mutation(1).withStage(stage.withWeeklyCompletedRuns(2))).stageChanged());
  }

  @Test
  @DisplayName("고른 대상까지 판정된 도전이 있으면 여러 단계를 한 번에 오른다")
  void promotionCanSkipStagesWithJudgedTarget() {
    MeasurementResult m = measurement(assessmentRun);
    StageState five =
        firstStage(UUID.randomUUID(), m.id())
            .withCurrentStageNumber(5)
            .withReachedAt(Instant.parse("2026-10-19T00:00:00Z"));
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withStage(five).withMeasurements(byId(MeasurementResult::id, m));
    Instant later = Instant.parse("2026-10-20T00:00:00Z");

    refs.promoted.add(8);
    assertTrue(
        plan(before, mutation(1).withStage(five.withCurrentStageNumber(8).withReachedAt(later)))
            .stageChanged());

    // 다른 도전으로 6이 먼저 반영된 뒤 늦게 온 8 통과도 같은 근거로 받는다.
    FoundationSnapshot six = before.withStage(five.withCurrentStageNumber(6));
    assertTrue(
        plan(
                six,
                mutation(1)
                    .withStage(
                        five.withCurrentStageNumber(8)
                            .withReachedAt(Instant.parse("2026-10-21T00:00:00Z"))))
            .stageChanged());

    // 내려가는 변경은 판정 근거와 상관없이 거절한다.
    refs.promoted.add(4);
    assertReason(
        "STAGE_NUMBER",
        () ->
            plan(
                before,
                mutation(1).withStage(five.withCurrentStageNumber(4).withReachedAt(later))));
  }

  @Test
  @DisplayName("첫 측정 예약은 RESERVED를 거치지 않고 1.6.0부터 RESERVED는 새로 쓰지 않는다")
  void initialReservationSkipsReserved() {
    MeasurementResult m = measurement(assessmentRun);
    LadderReservation r = awaiting(m.id());
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withMeasurements(byId(MeasurementResult::id, m))
            .withLadderReservations(byId(LadderReservation::id, r));

    assertReason(
        "RESERVATION_TRANSITION_INVALID",
        () -> plan(before, mutation(1).withLadderReservations(List.of(reserved(r)))));
  }

  @Test
  @DisplayName("1.6.0 전 RESERVED 재측정 예약은 CANCELLED로 닫는 것만 받고 적용은 거절한다")
  void legacyReservedOnlyCancels() {
    MeasurementResult first = measurement(assessmentRun);
    UUID ladderId = UUID.randomUUID();
    StageState stage = firstStage(ladderId, first.id());
    UUID reRun = UUID.randomUUID();
    refs.runs.put(reRun, RunKind.ASSESSMENT);
    MeasurementResult re = measurement(reRun, MeasurementType.REASSESSMENT, 1_950_000L);
    LadderReservation reservedRow = reserved(awaiting(re.id(), LadderBoundary.NEXT_STAGE_RUN));
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withStage(stage)
            .withMeasurements(byId(MeasurementResult::id, first, re))
            .withLadderReservations(byId(LadderReservation::id, reservedRow));

    // 저장된 이전 행을 그대로 다시 보내면 바뀐 것이 없다.
    assertFalse(
        plan(before, mutation(3).withLadderReservations(List.of(reservedRow))).hasChanges());

    UUID newLadder = UUID.randomUUID();
    assertReason(
        "RESERVATION_TRANSITION_INVALID",
        () ->
            plan(
                before,
                mutation(3)
                    .withStage(stage.withLadderId(newLadder).withAssessmentId(re.id()))
                    .withLadderReservations(
                        List.of(applied(reservedRow, newLadder, 2, FoundationSamples.SELECTED_AT)))
                    .withLadderHistory(List.of(replacement(ladderId, newLadder, reRun)))));

    LadderReservation cancelled = reservedRow.withStatus(LadderReservationStatus.CANCELLED);
    assertEquals(
        List.of(cancelled),
        plan(before, mutation(3).withLadderReservations(List.of(cancelled))).reservationUpdates());
  }

  @Test
  @DisplayName("사다리 교체 이력은 append-only다")
  void historyIsAppendOnly() {
    MeasurementResult first = measurement(assessmentRun);
    UUID ladderId = UUID.randomUUID();
    UUID newLadder = UUID.randomUUID();
    LadderHistory history = replacement(ladderId, newLadder, assessmentRun);
    FoundationSnapshot after =
        FoundationSnapshot.EMPTY
            .withStage(firstStage(newLadder, first.id()).withCurrentStageNumber(2))
            .withMeasurements(byId(MeasurementResult::id, first))
            .withLadderHistory(byId(LadderHistory::id, history));

    assertFalse(plan(after, mutation(4).withLadderHistory(List.of(history))).hasChanges());
    assertReason(
        "HISTORY_APPEND_ONLY",
        () ->
            plan(
                after,
                mutation(4)
                    .withLadderHistory(
                        List.of(
                            history.withPreviousLastStageNumber(2).withNewStartStageNumber(3)))));
  }

  @Test
  @DisplayName("1.6.0부터 KEEP·KEPT는 새로 쓰지 않고 저장된 KEPT는 다시 바꿀 수 없다")
  void keptIsFinal() {
    UUID reRun = UUID.randomUUID();
    refs.runs.put(reRun, RunKind.ASSESSMENT);
    MeasurementResult re = measurement(reRun, MeasurementType.REASSESSMENT, 1_950_000L);
    LadderReservation waiting = awaiting(re.id(), LadderBoundary.NEXT_STAGE_RUN);
    LadderReservation kept =
        reserved(waiting).withChoice(LadderChoice.KEEP).withStatus(LadderReservationStatus.KEPT);
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withMeasurements(byId(MeasurementResult::id, re))
            .withLadderReservations(byId(LadderReservation::id, waiting));

    assertReason(
        "RESERVATION_TRANSITION_INVALID",
        () -> plan(before, mutation(1).withLadderReservations(List.of(kept))));

    FoundationSnapshot afterKept = before.withLadderReservations(byId(LadderReservation::id, kept));
    assertFalse(plan(afterKept, mutation(2).withLadderReservations(List.of(kept))).hasChanges());
    assertReason(
        "RESERVATION_TRANSITION",
        () ->
            plan(
                afterKept,
                mutation(2)
                    .withLadderReservations(
                        List.of(kept.withStatus(LadderReservationStatus.CANCELLED)))));
  }

  @Test
  @DisplayName("1.6.0 전 값(RECORD·EASIER·KEEP·RESERVED·KEPT·NEXT_STAGE_RUN)으로 새 행을 만들면 거절한다")
  void rejectsLegacyValuesOnNewRows() {
    MeasurementResult m = measurement(assessmentRun);
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withMeasurements(byId(MeasurementResult::id, m));
    LadderReservation fresh = awaiting(m.id());
    List<LadderReservation> legacy =
        List.of(
            fresh
                .withAxis(Axis.RECORD)
                .withGoal(FoundationSamples.RECORD_GOAL)
                .withRecommendedFirstGoal(FoundationSamples.LEGACY_FIRST_GOAL),
            reserved(fresh),
            reserved(fresh).withChoice(LadderChoice.EASIER),
            reserved(fresh).withChoice(LadderChoice.KEEP).withStatus(LadderReservationStatus.KEPT),
            fresh.withBoundary(LadderBoundary.NEXT_STAGE_RUN));
    for (LadderReservation r : legacy) {
      assertReason(
          "RESERVATION_TRANSITION_INVALID",
          () -> plan(before, mutation(1).withLadderReservations(List.of(r))));
    }

    StageState stage = firstStage(UUID.randomUUID(), m.id());
    FoundationSnapshot staged = before.withStage(stage);
    StageState recordStage =
        stage
            .withAxis(Axis.RECORD)
            .withMaintenanceGoal(FoundationSamples.LEGACY_FIRST_GOAL)
            .withFirstStageGoal(FoundationSamples.LEGACY_FIRST_GOAL);
    assertReason("LEGACY_VALUE", () -> plan(staged, mutation(1).withStage(recordStage)));

    LadderHistory recordHistory =
        replacement(stage.ladderId(), UUID.randomUUID(), assessmentRun)
            .withNewAxis(Axis.RECORD)
            .withNewGoal(FoundationSamples.RECORD_GOAL);
    assertReason(
        "LEGACY_VALUE", () -> plan(staged, mutation(1).withLadderHistory(List.of(recordHistory))));

    // 저장된 1.6.0 전 stage는 그대로 읽히고, 같은 값을 다시 보내도 바뀐 것이 없다.
    FoundationSnapshot legacyStage = before.withStage(recordStage);
    assertFalse(plan(legacyStage, mutation(1).withStage(recordStage)).hasChanges());
  }

  @Test
  @DisplayName("진행 중인 여정은 하나만 두고 끝난 여정은 여러 개 둘 수 있다")
  void keepsOneActiveJourney() {
    Journey active = FoundationSamples.journey(UUID.randomUUID());
    Journey ended =
        FoundationSamples.journey(UUID.randomUUID())
            .withEndedAt(FoundationSamples.SELECTED_AT.plusSeconds(60))
            .withEndReason(JourneyEndReason.NEXT_JOURNEY);
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withJourneys(byId(Journey::id, active, ended));

    assertReason(
        "JOURNEY_ACTIVE_ONE",
        () ->
            plan(
                before,
                mutation(1).withJourneys(List.of(FoundationSamples.journey(UUID.randomUUID())))));
    assertFalse(plan(before, mutation(1).withJourneys(List.of(active, ended))).hasChanges());
  }

  @Test
  @DisplayName("다른 계정이 쓰는 id는 받지 않는다")
  void rejectsForeignIds() {
    GoalChange change = weeklyFrequencyChange();
    refs.foreign.add(change.id());

    assertReason(
        "ID_UNAVAILABLE",
        () -> plan(FoundationSnapshot.EMPTY, mutation(0).withGoalChanges(List.of(change))));

    Journey journey = FoundationSamples.journey(UUID.randomUUID());
    refs.foreign.add(journey.id());
    assertReason(
        "ID_UNAVAILABLE",
        () -> plan(FoundationSnapshot.EMPTY, mutation(0).withJourneys(List.of(journey))));
  }

  @Test
  @DisplayName("여정이 있는 stage는 진행 중 여정의 사다리·종류와 같고 번호가 단계 수 안이어야 한다")
  void stageMustMatchActiveJourney() {
    MeasurementResult m = measurement(assessmentRun);
    Journey journey = FoundationSamples.journey(UUID.randomUUID());
    StageState stage = FoundationSamples.journeyStage(journey, m.id());
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withStage(stage)
            .withMeasurements(byId(MeasurementResult::id, m))
            .withJourneys(byId(Journey::id, journey));

    assertTrue(
        plan(before, mutation(1).withStage(stage.withWeeklyCompletedRuns(1))).stageChanged());
    assertReason(
        "JOURNEY_STAGE_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(
                        stage.withWeeklyCompletedRuns(1).withJourneyKind(JourneyKind.REDUCE))));
    assertReason(
        "JOURNEY_STAGE_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(stage.withWeeklyCompletedRuns(1).withJourneyId(UUID.randomUUID()))));
    refs.promoted.add(11);
    assertReason(
        "JOURNEY_STAGE_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(
                        stage
                            .withCurrentStageNumber(11)
                            .withReachedAt(FoundationSamples.SELECTED_AT.plusSeconds(60)))));
    assertReason(
        "JOURNEY_STAGE_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(
                        stage
                            .withWeeklyCompletedRuns(1)
                            .withJourneyId(null)
                            .withJourneyKind(null))));
  }

  @Test
  @DisplayName("끝난 여정은 바꾸거나 종료 값을 다시 채울 수 없고 진행 중 여정은 끝내는 것만 된다")
  void endedJourneyIsFinal() {
    Journey active = FoundationSamples.journey(UUID.randomUUID());
    Journey ended =
        FoundationSamples.journey(UUID.randomUUID())
            .withEndedAt(FoundationSamples.SELECTED_AT.plusSeconds(60))
            .withEndReason(JourneyEndReason.NEXT_JOURNEY);
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY.withJourneys(byId(Journey::id, active, ended));

    assertReason(
        "JOURNEY_FINAL",
        () ->
            plan(
                before,
                mutation(1)
                    .withJourneys(List.of(ended.withEndReason(JourneyEndReason.GOAL_CHANGE)))));
    assertReason(
        "JOURNEY_FINAL",
        () ->
            plan(
                before,
                mutation(1)
                    .withJourneys(
                        List.of(
                            ended.withEndedAt(FoundationSamples.SELECTED_AT.plusSeconds(120))))));
    assertReason(
        "JOURNEY_IMMUTABLE",
        () -> plan(before, mutation(1).withJourneys(List.of(active.withStageCount(12)))));
    assertReason(
        "JOURNEY_CREATE",
        () ->
            plan(
                FoundationSnapshot.EMPTY,
                mutation(0).withJourneys(List.of(ended.withId(UUID.randomUUID())))));
    // 진행 중 여정을 stage 전환 없이 끝내지 않는다.
    assertReason(
        "JOURNEY_SWITCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withJourneys(
                        List.of(
                            active
                                .withEndedAt(FoundationSamples.SELECTED_AT.plusSeconds(60))
                                .withEndReason(JourneyEndReason.NEXT_JOURNEY)))));
  }

  @Test
  @DisplayName("다음 여정 전환은 이전 여정 종료와 같은 사유의 이력 1건이 함께 오고 새 여정 스테이지 1에서 시작한다")
  void nextJourneySwitch() {
    MeasurementResult m = measurement(assessmentRun);
    Journey current = FoundationSamples.journey(UUID.randomUUID());
    StageState stage = FoundationSamples.journeyStage(current, m.id()).withCurrentStageNumber(10);
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withStage(stage)
            .withMeasurements(byId(MeasurementResult::id, m))
            .withJourneys(byId(Journey::id, current));
    UUID lastPassedRun = UUID.randomUUID();
    refs.runs.put(lastPassedRun, RunKind.CHALLENGE);
    Instant at = FoundationSamples.SELECTED_AT.plusSeconds(3600);
    Journey next =
        FoundationSamples.journey(UUID.randomUUID())
            .withKind(JourneyKind.REDUCE)
            .withStartBasis(JourneyStartBasis.PREVIOUS_JOURNEY)
            .withStartBasisId(current.id())
            .withStartedAt(at);
    Journey closed = current.withEndedAt(at).withEndReason(JourneyEndReason.NEXT_JOURNEY);
    StageState nextStage = FoundationSamples.journeyStage(next, m.id()).withReachedAt(at);
    LadderHistory history =
        journeySwitch(current, next, LadderReplacementReason.NEXT_JOURNEY, lastPassedRun, 10);

    FoundationPlan ok =
        plan(
            before,
            mutation(1)
                .withStage(nextStage)
                .withJourneys(List.of(closed, next))
                .withLadderHistory(List.of(history)));
    assertEquals(List.of(closed, next), ok.journeyUpserts());
    assertEquals(List.of(history), ok.historyInserts());

    // 이전 여정을 끝내지 않음
    assertReason(
        "JOURNEY_ACTIVE_ONE",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(nextStage)
                    .withJourneys(List.of(next))
                    .withLadderHistory(List.of(history))));
    // 이력 없음
    assertReason(
        "JOURNEY_SWITCH",
        () -> plan(before, mutation(1).withStage(nextStage).withJourneys(List.of(closed, next))));
    // 종료 사유와 이력 사유가 다름
    assertReason(
        "JOURNEY_SWITCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(nextStage)
                    .withJourneys(
                        List.of(closed.withEndReason(JourneyEndReason.REASSESSMENT), next))
                    .withLadderHistory(List.of(history))));
    // 새 여정은 스테이지 1에서 시작
    assertReason(
        "HISTORY_START_STAGE",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(nextStage)
                    .withJourneys(List.of(closed, next))
                    .withLadderHistory(List.of(history.withNewStartStageNumber(11)))));
    // NEXT_JOURNEY는 여정 필드 없이 이어 붙인 번호로 보낼 수 없다
    LadderHistory legacyShaped =
        history
            .withNewJourneyId(null)
            .withNewJourneyKind(null)
            .withPreviousJourneyId(null)
            .withNewStartStageNumber(11);
    assertReason(
        "HISTORY_JOURNEY_FIELDS",
        () -> plan(before, mutation(1).withLadderHistory(List.of(legacyShaped))));
    assertReason(
        "HISTORY_JOURNEY_FIELDS",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(nextStage)
                    .withJourneys(List.of(closed, next))
                    .withLadderHistory(List.of(history.withPreviousJourneyId(null)))));
    // NEXT_JOURNEY는 직전 여정에서 깬 run이 필요하다
    assertReason(
        "HISTORY_REFERENCE",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(nextStage)
                    .withJourneys(List.of(closed, next))
                    .withLadderHistory(List.of(history.withReferenceRunId(null)))));
  }

  @Test
  @DisplayName("여정 중간 재측정은 확인 즉시 적용하고 지금 여정을 REASSESSMENT로 끝내는 전환과 함께 온다")
  void reassessmentStartsNewJourney() {
    MeasurementResult first = measurement(assessmentRun);
    Journey current = FoundationSamples.journey(UUID.randomUUID());
    StageState stage =
        FoundationSamples.journeyStage(current, first.id()).withCurrentStageNumber(4);
    UUID reRun = UUID.randomUUID();
    refs.runs.put(reRun, RunKind.ASSESSMENT);
    MeasurementResult re = measurement(reRun, MeasurementType.REASSESSMENT, null);
    LadderReservation waiting = awaiting(re.id());
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withStage(stage)
            .withMeasurements(byId(MeasurementResult::id, first, re))
            .withLadderReservations(byId(LadderReservation::id, waiting))
            .withJourneys(byId(Journey::id, current));
    Instant at = FoundationSamples.SELECTED_AT.plusSeconds(3600);
    Journey next =
        FoundationSamples.journey(UUID.randomUUID()).withStartBasisId(re.id()).withStartedAt(at);
    Journey closed = current.withEndedAt(at).withEndReason(JourneyEndReason.REASSESSMENT);
    StageState nextStage = FoundationSamples.journeyStage(next, re.id()).withReachedAt(at);
    LadderReservation applied = applied(waiting, next.ladderId()).withAppliedJourneyId(next.id());
    LadderHistory history =
        journeySwitch(current, next, LadderReplacementReason.REASSESSMENT, reRun, 4);

    FoundationPlan ok =
        plan(
            before,
            mutation(1)
                .withStage(nextStage)
                .withLadderReservations(List.of(applied))
                .withJourneys(List.of(closed, next))
                .withLadderHistory(List.of(history)));
    assertEquals(LadderReservationStatus.APPLIED, single(ok.reservationUpdates()).status());

    assertReason(
        "STAGE_EXISTS",
        () ->
            plan(
                FoundationSnapshot.EMPTY
                    .withStage(stage)
                    .withMeasurements(byId(MeasurementResult::id, first))
                    .withLadderReservations(byId(LadderReservation::id, awaiting(first.id()))),
                mutation(1)
                    .withLadderReservations(
                        List.of(applied(awaiting(first.id()), next.ladderId())))));
    assertReason(
        "JOURNEY_STAGE_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(nextStage)
                    .withLadderReservations(List.of(applied.withAppliedJourneyId(current.id())))
                    .withJourneys(List.of(closed, next))
                    .withLadderHistory(List.of(history))));
  }

  @Test
  @DisplayName("1.6.0 전 stage를 첫 여정으로 바꾸는 변경은 이력 없이 받고 남은 RESERVED 예약은 CANCELLED로 닫는다")
  void legacyStageBecomesFirstJourney() {
    MeasurementResult m = measurement(assessmentRun);
    StageState legacy =
        firstStage(UUID.randomUUID(), m.id())
            .withAxis(Axis.RECORD)
            .withMaintenanceGoal(FoundationSamples.LEGACY_FIRST_GOAL)
            .withFirstStageGoal(FoundationSamples.LEGACY_FIRST_GOAL)
            .withFirstStageNumber(5)
            .withCurrentStageNumber(7);
    UUID reRun = UUID.randomUUID();
    refs.runs.put(reRun, RunKind.ASSESSMENT);
    MeasurementResult re = measurement(reRun, MeasurementType.REASSESSMENT, null);
    LadderReservation reservedRow = reserved(awaiting(re.id(), LadderBoundary.NEXT_STAGE_RUN));
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withStage(legacy)
            .withMeasurements(byId(MeasurementResult::id, m, re))
            .withLadderReservations(byId(LadderReservation::id, reservedRow));
    Journey journey = FoundationSamples.journey(UUID.randomUUID()).withStartBasisId(m.id());
    StageState first =
        FoundationSamples.journeyStage(journey, m.id())
            .withReachedAt(FoundationSamples.SELECTED_AT.plusSeconds(60));

    FoundationPlan ok =
        plan(
            before,
            mutation(1)
                .withStage(first)
                .withJourneys(List.of(journey))
                .withLadderReservations(
                    List.of(reservedRow.withStatus(LadderReservationStatus.CANCELLED))));
    assertTrue(ok.stageChanged());
    assertEquals(List.of(), ok.historyInserts());
    assertEquals(List.of(journey), ok.journeyUpserts());

    // 승급 규칙을 건너뛰는 점프: 스테이지 1이 아님
    assertReason(
        "FIRST_JOURNEY_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(first.withCurrentStageNumber(5))
                    .withJourneys(List.of(journey))));
    // 마지막으로 적용한 측정이 아닌 다른 측정을 근거로 씀
    assertReason(
        "FIRST_JOURNEY_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(first.withAssessmentId(re.id()))
                    .withJourneys(List.of(journey.withStartBasisId(re.id())))));
    // 측정이 아닌 근거로 만든 여정
    assertReason(
        "FIRST_JOURNEY_MISMATCH",
        () ->
            plan(
                before,
                mutation(1)
                    .withStage(first)
                    .withJourneys(List.of(journey.withStartBasis(JourneyStartBasis.GOAL_CHANGE)))));
    // 이번 변경에서 만든 여정이 아니라 이미 저장된 여정에 붙임
    FoundationSnapshot withJourney = before.withJourneys(byId(Journey::id, journey));
    assertReason("FIRST_JOURNEY_MISMATCH", () -> plan(withJourney, mutation(1).withStage(first)));
  }

  private LadderHistory journeySwitch(
      Journey previous,
      Journey next,
      LadderReplacementReason reason,
      UUID referenceRun,
      int previousLast) {
    return new LadderHistory(
        UUID.randomUUID(),
        previous.ladderId(),
        next.ladderId(),
        reason,
        referenceRun,
        null,
        next.startedAt(),
        next.startedAt(),
        FoundationSamples.NEXT_MONDAY,
        previousLast,
        1,
        next.axis(),
        FoundationSamples.FIRST_GOAL,
        null,
        previous.id(),
        next.id(),
        next.kind(),
        null);
  }

  private LadderHistory replacement(UUID previous, UUID next, UUID runId) {
    return new LadderHistory(
        UUID.randomUUID(),
        previous,
        next,
        LadderReplacementReason.REASSESSMENT,
        runId,
        null,
        FoundationSamples.SELECTED_AT,
        FoundationSamples.SELECTED_AT,
        FoundationSamples.MONDAY,
        1,
        2,
        Axis.DISTANCE,
        FoundationSamples.TARGET_GOAL);
  }

  private FoundationPlan plan(FoundationSnapshot before, FoundationMutation mutation) {
    return FoundationTransitions.plan(before, mutation, refs);
  }

  private static void assertReason(String reason, Executable block) {
    BusinessRuleException e = assertThrows(BusinessRuleException.class, block);
    assertEquals(422, e.getStatus().value());
    assertEquals(reason, e.getDetails().get("reason"));
  }

  @SafeVarargs
  private static <T> Map<UUID, T> byId(Function<T, UUID> id, T... items) {
    Map<UUID, T> map = new LinkedHashMap<>();
    for (T item : items) {
      map.put(id.apply(item), item);
    }
    return map;
  }

  private static <T> T single(List<T> items) {
    assertEquals(1, items.size(), items.toString());
    return items.get(0);
  }

  private static final class FakeReferences implements FoundationReferences {
    final Map<UUID, RunKind> runs = new HashMap<>();
    final Set<UUID> foreign = new HashSet<>();
    final Set<Integer> promoted = new HashSet<>();

    @Override
    @Nullable
    public RunKind runKind(UUID runId) {
      return runs.get(runId);
    }

    @Override
    public boolean isForeignId(FoundationTable table, UUID id) {
      return foreign.contains(id);
    }

    @Override
    public boolean hasPromotedChallenge(int stageNumber) {
      return promoted.contains(stageNumber);
    }
  }
}
