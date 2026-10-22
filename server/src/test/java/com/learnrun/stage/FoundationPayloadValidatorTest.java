package com.learnrun.stage;

import static com.learnrun.stage.FoundationSamples.mutation;
import static com.learnrun.stage.FoundationSamples.weeklyFrequencyChange;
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
  @DisplayName("재측정 KEEP 예약만 selectedFirstGoal 축이 예약 축과 달라도 받는다")
  void allowsKeepSelectedGoalOnOtherAxis() {
    Goal durationGoal = new Goal(Axis.DURATION, 1_200_000L, null, null, null, null);
    LadderReservation kept =
        FoundationSamples.awaiting(UUID.randomUUID(), LadderBoundary.NEXT_STAGE_RUN)
            .withChoice(LadderChoice.KEEP)
            .withSelectedFirstGoal(durationGoal)
            .withSelectedAt(FoundationSamples.SELECTED_AT)
            .withStatus(LadderReservationStatus.KEPT);
    validator.validate(mutation(0).withLadderReservations(List.of(kept)));

    LadderReservation reserved =
        FoundationSamples.reserved(
                FoundationSamples.awaiting(UUID.randomUUID(), LadderBoundary.NEXT_STAGE_RUN))
            .withSelectedFirstGoal(durationGoal);
    ValidationException e =
        assertThrows(
            ValidationException.class,
            () -> validator.validate(mutation(0).withLadderReservations(List.of(reserved))));
    @SuppressWarnings("unchecked")
    List<String> violations = (List<String>) e.getDetails().get("violations");
    assertTrue(
        violations.stream().anyMatch(it -> it.contains("selectedFirstGoal.axis must equal axis")));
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
