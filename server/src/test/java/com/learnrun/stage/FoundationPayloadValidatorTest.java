package com.learnrun.stage;

import static com.learnrun.stage.FoundationSamples.mutation;
import static com.learnrun.stage.FoundationSamples.weeklyFrequencyChange;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.DoubleNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.support.TestObjectMapper;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FoundationPayloadValidatorTest {
  private final ObjectMapper mapper = TestObjectMapper.instance;
  private final FoundationPayloadValidator validator = new FoundationPayloadValidator(mapper);

  @Test
  @DisplayName("Goal은 축에 맞는 값만 채운다")
  void goalAllowsAxisFieldsOnly() {
    assertEquals(List.of(), new Goal(Axis.RECORD, null, 5000.0, null, null, null).violations());
    assertEquals(List.of(), new Goal(Axis.WEIGHT, null, null, null, null, null).violations());
    assertFalse(new Goal(Axis.RECORD, null, null, 1L, null, null).violations().isEmpty());
    assertFalse(new Goal(Axis.DURATION, 60_000L, 1.0, null, null, null).violations().isEmpty());
    assertFalse(new Goal(Axis.DISTANCE, null, Double.NaN, null, null, null).violations().isEmpty());
  }

  @Test
  @DisplayName("stage 범위·월요일·PaceRange 순서를 400으로 거절한다")
  void rejectsStageValues() {
    StageState stage =
        FoundationSamples.firstStage(UUID.randomUUID(), UUID.randomUUID())
            .withBelongingWeek(LocalDate.parse("2026-10-13"))
            .withTargetPace(FoundationSamples.PACE.withFastSecPerKm(500.0));

    ValidationException e =
        assertThrows(
            ValidationException.class, () -> validator.validate(mutation(0).withStage(stage)));

    assertEquals(400, e.getStatus().value());
    @SuppressWarnings("unchecked")
    List<String> violations = (List<String>) e.getDetails().get("violations");
    assertTrue(violations.stream().anyMatch(it -> it.contains("belongingWeek")));
    assertTrue(
        violations.stream().anyMatch(it -> it.contains("fastSecPerKm must be <= slowSecPerKm")));
  }

  @Test
  @DisplayName("체중 목표는 유효해도 달리기 스테이지 축으로 동기화할 수 없다")
  void rejectsWeightStageAxis() {
    StageState stage =
        FoundationSamples.firstStage(UUID.randomUUID(), UUID.randomUUID()).withAxis(Axis.WEIGHT);
    ValidationException stageError =
        assertThrows(
            ValidationException.class, () -> validator.validate(mutation(0).withStage(stage)));
    assertEquals(400, stageError.getStatus().value());
    @SuppressWarnings("unchecked")
    List<String> stageViolations = (List<String>) stageError.getDetails().get("violations");
    assertTrue(
        stageViolations.stream()
            .anyMatch(it -> it.contains("stage.axis must be a running stage axis")));

    LadderReservation reservation =
        FoundationSamples.awaiting(UUID.randomUUID()).withAxis(Axis.WEIGHT);
    ValidationException reservationError =
        assertThrows(
            ValidationException.class,
            () -> validator.validate(mutation(0).withLadderReservations(List.of(reservation))));
    assertEquals(400, reservationError.getStatus().value());
    @SuppressWarnings("unchecked")
    List<String> reservationViolations =
        (List<String>) reservationError.getDetails().get("violations");
    assertTrue(
        reservationViolations.stream()
            .anyMatch(it -> it.contains("axis must be a running stage axis")));
  }

  @Test
  @DisplayName("KEEP은 추천과 같거나 다른 달리기 축의 현재 목표를 동기화한다")
  void acceptsKeptGoalAcrossRunningAxes() {
    for (Goal goal :
        List.of(
            new Goal(Axis.DURATION, 960_000L, null, null, null, null),
            new Goal(Axis.DISTANCE, null, 5000.0, null, null, null),
            FoundationSamples.RECORD_GOAL)) {
      LadderReservation reservation = keptReservation(goal);

      assertDoesNotThrow(
          () -> validator.validate(mutation(0).withLadderReservations(List.of(reservation))),
          goal.axis().name());
    }
  }

  @Test
  @DisplayName("기본과 조금 쉽게는 추천과 다른 축의 선택 목표를 400으로 거절한다")
  void rejectsMismatchedSelectedGoalForReplacement() {
    for (LadderChoice choice : List.of(LadderChoice.DEFAULT, LadderChoice.EASIER)) {
      LadderReservation reservation =
          keptReservation(FoundationSamples.RECORD_GOAL)
              .withChoice(choice)
              .withStatus(LadderReservationStatus.RESERVED);

      ValidationException error =
          assertThrows(
              ValidationException.class,
              () -> validator.validate(mutation(0).withLadderReservations(List.of(reservation))));

      assertEquals(400, error.getStatus().value());
      assertEquals(
          List.of("ladderReservations[0].selectedFirstGoal.axis must equal axis"),
          error.getDetails().get("violations"));
    }
  }

  @Test
  @DisplayName("KEEP도 체중 목표와 잘못된 선택 목표 값을 400으로 거절한다")
  void rejectsInvalidKeptGoals() {
    for (Goal goal :
        List.of(
            new Goal(Axis.WEIGHT, null, null, null, null, null),
            new Goal(Axis.RECORD, null, 0.0, null, null, null))) {
      LadderReservation reservation = keptReservation(goal);

      ValidationException error =
          assertThrows(
              ValidationException.class,
              () -> validator.validate(mutation(0).withLadderReservations(List.of(reservation))));

      assertEquals(400, error.getStatus().value());
      assertTrue(error.getDetails().get("violations").toString().contains("selectedFirstGoal"));
    }
  }

  private LadderReservation keptReservation(Goal currentGoal) {
    return FoundationSamples.awaiting(UUID.randomUUID(), LadderBoundary.NEXT_STAGE_RUN)
        .withAxis(Axis.DURATION)
        .withGoal(null)
        .withRecommendedFirstGoal(new Goal(Axis.DURATION, 960_000L, null, null, null, null))
        .withChoice(LadderChoice.KEEP)
        .withSelectedFirstGoal(currentGoal)
        .withSelectedAt(FoundationSamples.SELECTED_AT)
        .withStatus(LadderReservationStatus.KEPT);
  }

  @Test
  @DisplayName("목표 변경 값은 field 타입과 맞아야 하고 Goal 값은 정규화한다")
  void normalizesGoalChangeValues() {
    GoalChange wrong = weeklyFrequencyChange().withField(GoalChangeField.AXIS);
    assertThrows(
        ValidationException.class,
        () -> validator.validate(mutation(0).withGoalChanges(List.of(wrong))));

    ObjectNode goalNode =
        mapper.createObjectNode().put("axis", "RECORD").put("distanceMeters", 5000);
    GoalChange goalChange =
        weeklyFrequencyChange()
            .withField(GoalChangeField.GOAL)
            .withPreviousValue(goalNode)
            .withNewValue(goalNode.deepCopy());
    List<GoalChange> normalizedChanges =
        validator.validate(mutation(0).withGoalChanges(List.of(goalChange))).goalChanges();
    assertEquals(1, normalizedChanges.size());
    GoalChange normalized = normalizedChanges.get(0);
    assertEquals(new DoubleNode(5000.0), normalized.newValue().get("distanceMeters"));

    GoalChange axisChange =
        weeklyFrequencyChange()
            .withField(GoalChangeField.AXIS)
            .withPreviousValue(new TextNode("RECORD"))
            .withNewValue(new TextNode("SPEED"));
    assertThrows(
        ValidationException.class,
        () -> validator.validate(mutation(0).withGoalChanges(List.of(axisChange))));
  }

  @Test
  @DisplayName("목록 안 id 중복과 잘못된 시간대를 거절한다")
  void rejectsDuplicateIdsAndBadZone() {
    GoalChange change = weeklyFrequencyChange();
    assertThrows(
        ValidationException.class,
        () -> validator.validate(mutation(0).withGoalChanges(List.of(change, change))));
    assertThrows(
        ValidationException.class,
        () ->
            validator.validate(
                mutation(0).withGoalChanges(List.of(change.withZoneId("Mars/Base")))));
  }
}
