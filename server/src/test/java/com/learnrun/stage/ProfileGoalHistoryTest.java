package com.learnrun.stage;

import static com.learnrun.stage.FoundationSamples.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ProfileGoalHistoryTest {
  private final UUID run = UUID.randomUUID();
  private final UUID profileChange = UUID.randomUUID();
  private final MeasurementResult measured = measurement(run);
  private final StageState previous =
      firstStage(UUID.randomUUID(), measured.id()).withCurrentStageNumber(8);
  private final Goal nextGoal = new Goal(Axis.DISTANCE, null, 3100.0, null, null, null);
  private final StageState next =
      previous
          .withLadderId(UUID.randomUUID())
          .withFirstStageNumber(9)
          .withCurrentStageNumber(9)
          .withAxis(Axis.DISTANCE)
          .withFirstStageGoal(nextGoal)
          .withMaintenanceGoal(nextGoal);
  private final LadderHistory direct =
      new LadderHistory(
          UUID.randomUUID(),
          previous.ladderId(),
          next.ladderId(),
          LadderReplacementReason.GOAL_CHANGE,
          run,
          null,
          SELECTED_AT,
          SELECTED_AT,
          MONDAY,
          8,
          9,
          Axis.DISTANCE,
          nextGoal,
          profileChange);
  private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
  private final FoundationPayloadValidator validator = new FoundationPayloadValidator(mapper);

  private FoundationSnapshot before(Map<UUID, GoalChange> changes) {
    return new FoundationSnapshot(
        previous, changes, Map.of(measured.id(), measured), Map.of(), Map.of());
  }

  private FoundationReferences refs(boolean owned) {
    return new FoundationReferences() {
      public RunKind runKind(UUID id) {
        return owned && run.equals(id) ? RunKind.ASSESSMENT : null;
      }

      public boolean isForeignId(FoundationTable table, UUID id) {
        return false;
      }

      public boolean hasPromotedChallenge(int stage) {
        return false;
      }
    };
  }

  private FoundationMutation request(LadderHistory history) {
    return mutation(0).withStage(next).withLadderHistory(List.of(history));
  }

  @Test
  void acceptsOwnedDirectProfileChangeAndReplayIsIdempotent() {
    var request = validator.validate(request(direct));
    var plan = FoundationTransitions.plan(before(Map.of()), request, refs(true));
    assertEquals(List.of(direct), plan.historyInserts());
    assertEquals(next, plan.after().stage());
    assertTrue(
        FoundationTransitions.plan(plan.after(), request, refs(true)).historyInserts().isEmpty());
    assertThrows(
        BusinessRuleException.class,
        () ->
            FoundationTransitions.plan(
                plan.after(), request(direct.withProfileChangeId(UUID.randomUUID())), refs(true)));
  }

  @Test
  void retainsLegacyAppliedReservationRequirement() {
    GoalChange applied =
        new GoalChange(
            UUID.randomUUID(),
            GoalChangeField.AXIS,
            new com.fasterxml.jackson.databind.node.TextNode("RECORD"),
            new com.fasterxml.jackson.databind.node.TextNode("DISTANCE"),
            SELECTED_AT.minusSeconds(86400 * 7),
            MONDAY,
            "Asia/Seoul",
            GoalChangeStatus.APPLIED,
            SELECTED_AT,
            null);
    LadderHistory legacy =
        direct
            .withProfileChangeId(null)
            .withGoalChangeReservationId(applied.id())
            .withReferenceRunId(null);
    assertEquals(
        List.of(legacy),
        FoundationTransitions.plan(
                before(Map.of(applied.id(), applied)),
                validator.validate(request(legacy)),
                refs(true))
            .historyInserts());
    assertThrows(
        BusinessRuleException.class,
        () -> FoundationTransitions.plan(before(Map.of()), request(legacy), refs(true)));
    assertThrows(
        BusinessRuleException.class,
        () ->
            FoundationTransitions.plan(
                before(Map.of(applied.id(), applied.withStatus(GoalChangeStatus.PENDING))),
                request(legacy),
                refs(true)));
  }

  @Test
  void rejectsBothNeitherMissingRunForeignRunAndWrongReason() {
    for (LadderHistory invalid :
        List.of(
            direct.withGoalChangeReservationId(UUID.randomUUID()), direct.withProfileChangeId(null),
            direct.withReferenceRunId(null),
                direct.withReason(LadderReplacementReason.REASSESSMENT))) {
      assertThrows(ValidationException.class, () -> validator.validate(request(invalid)));
      assertThrows(
          BusinessRuleException.class,
          () -> FoundationTransitions.plan(before(Map.of()), request(invalid), refs(true)));
    }
    assertThrows(
        BusinessRuleException.class,
        () -> FoundationTransitions.plan(before(Map.of()), request(direct), refs(false)));
    assertThrows(
        BusinessRuleException.class,
        () ->
            FoundationTransitions.plan(
                before(Map.of()),
                request(direct).withStage(next.withCurrentStageNumber(10)),
                refs(true)));
    assertThrows(
        BusinessRuleException.class,
        () ->
            FoundationTransitions.plan(
                before(Map.of()),
                request(direct.withPreviousLadderId(UUID.randomUUID())),
                refs(true)));
  }

  @Test
  void oldAndNewJsonAndOldConstructorRemainCompatible() throws Exception {
    var legacy =
        new LadderHistory(
            direct.id(),
            direct.previousLadderId(),
            direct.newLadderId(),
            direct.reason(),
            direct.referenceRunId(),
            UUID.randomUUID(),
            direct.selectedAt(),
            direct.appliedAt(),
            direct.appliedWeek(),
            direct.previousLastStageNumber(),
            direct.newStartStageNumber(),
            direct.newAxis(),
            direct.newGoal());
    var oldJson = mapper.valueToTree(legacy);
    ((com.fasterxml.jackson.databind.node.ObjectNode) oldJson).remove("profileChangeId");
    assertEquals(legacy, mapper.treeToValue(oldJson, LadderHistory.class));
    assertNull(legacy.profileChangeId());
    assertEquals(direct, mapper.readValue(mapper.writeValueAsString(direct), LadderHistory.class));
  }
}
