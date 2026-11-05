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
  @DisplayName("첫 측정 예약은 RESERVED나 KEEP을 거치지 않는다")
  void initialReservationSkipsReserved() {
    MeasurementResult m = measurement(assessmentRun);
    LadderReservation r = awaiting(m.id());
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withMeasurements(byId(MeasurementResult::id, m))
            .withLadderReservations(byId(LadderReservation::id, r));

    assertReason(
        "RESERVATION_TRANSITION",
        () -> plan(before, mutation(1).withLadderReservations(List.of(reserved(r)))));
  }

  @Test
  @DisplayName("재측정 예약은 RESERVED 동안 stage를 바꾸지 않고 적용은 교체 이력과 함께 온다")
  void reassessmentAppliesWithHistory() {
    MeasurementResult first = measurement(assessmentRun);
    UUID ladderId = UUID.randomUUID();
    StageState stage = firstStage(ladderId, first.id());
    UUID reRun = UUID.randomUUID();
    refs.runs.put(reRun, RunKind.ASSESSMENT);
    MeasurementResult re = measurement(reRun, MeasurementType.REASSESSMENT, 1_950_000L);
    LadderReservation waiting = awaiting(re.id(), LadderBoundary.NEXT_STAGE_RUN);
    LadderReservation reservedRow = reserved(waiting);
    FoundationSnapshot before =
        FoundationSnapshot.EMPTY
            .withStage(stage)
            .withMeasurements(byId(MeasurementResult::id, first, re))
            .withLadderReservations(byId(LadderReservation::id, reservedRow));
    UUID newLadder = UUID.randomUUID();
    LadderReservation appliedRow =
        applied(reservedRow, newLadder, 2, FoundationSamples.SELECTED_AT);

    assertReason(
        "REPLACEMENT_MISMATCH",
        () -> plan(before, mutation(3).withLadderReservations(List.of(appliedRow))));

    LadderHistory history = replacement(ladderId, newLadder, reRun);
    StageState newStage =
        stage
            .withLadderId(newLadder)
            .withCurrentStageNumber(2)
            .withFirstStageNumber(2)
            .withAssessmentId(re.id());
    FoundationPlan ok =
        plan(
            before,
            mutation(3)
                .withStage(newStage)
                .withLadderReservations(List.of(appliedRow))
                .withLadderHistory(List.of(history)));
    assertEquals(List.of(history), ok.historyInserts());

    FoundationSnapshot after =
        before.withStage(newStage).withLadderHistory(byId(LadderHistory::id, history));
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
  @DisplayName("KEEP은 재측정에서만 고르고 KEPT는 다시 바꿀 수 없다")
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

    assertEquals(
        List.of(kept),
        plan(before, mutation(1).withLadderReservations(List.of(kept))).reservationUpdates());

    FoundationSnapshot afterKept = before.withLadderReservations(byId(LadderReservation::id, kept));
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
  @DisplayName("다른 계정이 쓰는 id는 받지 않는다")
  void rejectsForeignIds() {
    GoalChange change = weeklyFrequencyChange();
    refs.foreign.add(change.id());

    assertReason(
        "ID_UNAVAILABLE",
        () -> plan(FoundationSnapshot.EMPTY, mutation(0).withGoalChanges(List.of(change))));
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
        Axis.RECORD,
        FoundationSamples.RECORD_GOAL);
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
