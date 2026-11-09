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
    assertFalse(new Goal(Axis.DURATION, 60_000L, null, 1L, null, null).violations().isEmpty());
    assertFalse(new Goal(Axis.DISTANCE, null, Double.NaN, null, null, null).violations().isEmpty());
    assertFalse(new Goal(Axis.DISTANCE, 60_000L, 5000.0, null, null, null).violations().isEmpty());
  }

  @Test
  @DisplayName("1.6.0 Goal은 시간 고정에 목표 거리, 거리 고정에 목표 기록을 선택으로 더 둔다")
  void goalAllowsJourneyOptionalValues() {
    assertEquals(
        List.of(), new Goal(Axis.DURATION, 1_800_000L, 5000.0, null, null, null).violations());
    assertEquals(
        List.of(), new Goal(Axis.DISTANCE, null, 5000.0, 1_800_000L, null, null).violations());
    assertFalse(new Goal(Axis.DURATION, null, 5000.0, null, null, null).violations().isEmpty());
  }

  @Test
  @DisplayName("여정은 종류·축 조합, 단계 수 1~30, 종료 시각과 사유를 함께 채우는지 400으로 본다")
  void rejectsJourneyValues() {
    Journey ok = FoundationSamples.journey(UUID.randomUUID());
    validator.validate(mutation(0).withJourneys(List.of(ok)));
    validator.validate(
        mutation(0)
            .withJourneys(
                List.of(
                    ok.withEndedAt(ok.startedAt().plusSeconds(60))
                        .withEndReason(JourneyEndReason.NEXT_JOURNEY))));

    assertViolation(
        mutation(0).withJourneys(List.of(ok.withKind(JourneyKind.EXTEND))),
        "kind EXTEND does not allow axis DISTANCE");
    assertViolation(
        mutation(0)
            .withJourneys(
                List.of(
                    ok.withKind(JourneyKind.REDUCE)
                        .withAxis(Axis.DURATION)
                        .withFixedGoal(FoundationSamples.DURATION_GOAL)
                        .withFinalGoal(FoundationSamples.DURATION_GOAL))),
        "kind REDUCE does not allow axis DURATION");
    assertViolation(
        mutation(0).withJourneys(List.of(ok.withAxis(Axis.RECORD))),
        "axis must be DURATION or DISTANCE");
    assertViolation(mutation(0).withJourneys(List.of(ok.withStageCount(0))), "stageCount");
    assertViolation(mutation(0).withJourneys(List.of(ok.withStageCount(31))), "stageCount");
    assertViolation(
        mutation(0).withJourneys(List.of(ok.withEndedAt(ok.startedAt()))),
        "endedAt and endReason must be set together");
    assertViolation(
        mutation(0).withJourneys(List.of(ok.withEndReason(JourneyEndReason.GOAL_CHANGE))),
        "endedAt and endReason must be set together");
    assertViolation(
        mutation(0)
            .withJourneys(
                List.of(
                    ok.withEndedAt(ok.startedAt().minusSeconds(1))
                        .withEndReason(JourneyEndReason.REASSESSMENT))),
        "endedAt must not be before startedAt");
    assertViolation(
        mutation(0).withJourneys(List.of(ok.withFinalGoal(FoundationSamples.DURATION_GOAL))),
        "finalGoal.axis must equal axis");
    assertViolation(mutation(0).withJourneys(List.of(ok, ok)), "journeys ids must be unique");
  }

  @Test
  @DisplayName("stage·예약·이력의 여정 id와 종류는 함께 채우고 종류가 축을 허용해야 한다")
  void rejectsJourneyReferences() {
    StageState stage = FoundationSamples.firstStage(UUID.randomUUID(), UUID.randomUUID());
    assertViolation(
        mutation(0).withStage(stage.withJourneyId(UUID.randomUUID())),
        "stage.journeyId and journeyKind must be set together");
    assertViolation(
        mutation(0)
            .withStage(stage.withJourneyId(UUID.randomUUID()).withJourneyKind(JourneyKind.EXTEND)),
        "stage.journeyKind EXTEND does not allow axis DISTANCE");
    assertViolation(
        mutation(0)
            .withLadderReservations(
                List.of(
                    FoundationSamples.awaiting(UUID.randomUUID())
                        .withJourneyKind(JourneyKind.EXTEND))),
        "journeyKind EXTEND does not allow axis DISTANCE");
  }

  @Test
  @DisplayName("측정의 스테이지 규칙 버전은 비어 있으면 안 된다")
  void rejectsBlankStageRuleVersion() {
    MeasurementResult m = FoundationSamples.measurement(UUID.randomUUID());
    validator.validate(
        mutation(0).withMeasurements(List.of(m.withStageRuleVersion("stage-2.0.0"))));
    assertViolation(
        mutation(0).withMeasurements(List.of(m.withStageRuleVersion(" "))),
        "stageRuleVersion must not be blank");
  }

  private void assertViolation(FoundationMutation body, String expected) {
    ValidationException e = assertThrows(ValidationException.class, () -> validator.validate(body));
    assertEquals(400, e.getStatus().value());
    @SuppressWarnings("unchecked")
    List<String> violations = (List<String>) e.getDetails().get("violations");
    assertTrue(violations.stream().anyMatch(it -> it.contains(expected)), violations.toString());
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
