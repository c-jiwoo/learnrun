package com.learnrun.stage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 상태와 무관한 형식 검사(400). OpenAPI schema의 범위·형식과 data-model의 값 규칙을 본다. 통과하면 GoalChange 값을 field에 맞는
 * 타입으로 정규화한 mutation을 돌려준다.
 */
@Component
@RequiredArgsConstructor
public class FoundationPayloadValidator {
  private final ObjectMapper objectMapper;

  public FoundationMutation validate(FoundationMutation mutation) {
    List<String> issues = new ArrayList<>();
    if (mutation.baseRevision() < 0) {
      issues.add("baseRevision must be >= 0");
    }
    if (mutation.stage() != null) {
      checkStage("stage", mutation.stage(), issues);
    }
    List<GoalChange> goalChanges = new ArrayList<>();
    for (int i = 0; i < mutation.goalChanges().size(); i++) {
      goalChanges.add(
          checkGoalChange("goalChanges[" + i + "]", mutation.goalChanges().get(i), issues));
    }
    for (int i = 0; i < mutation.measurements().size(); i++) {
      checkMeasurement("measurements[" + i + "]", mutation.measurements().get(i), issues);
    }
    for (int i = 0; i < mutation.ladderReservations().size(); i++) {
      checkReservation(
          "ladderReservations[" + i + "]", mutation.ladderReservations().get(i), issues);
    }
    for (int i = 0; i < mutation.ladderHistory().size(); i++) {
      checkHistory("ladderHistory[" + i + "]", mutation.ladderHistory().get(i), issues);
    }
    checkUniqueIds("goalChanges", ids(mutation.goalChanges(), GoalChange::id), issues);
    checkUniqueIds("measurements", ids(mutation.measurements(), MeasurementResult::id), issues);
    checkUniqueIds(
        "ladderReservations", ids(mutation.ladderReservations(), LadderReservation::id), issues);
    checkUniqueIds("ladderHistory", ids(mutation.ladderHistory(), LadderHistory::id), issues);
    for (int i = 0; i < mutation.journeys().size(); i++) {
      checkJourney("journeys[" + i + "]", mutation.journeys().get(i), issues);
    }
    checkUniqueIds("journeys", ids(mutation.journeys(), Journey::id), issues);
    if (!issues.isEmpty()) {
      throw new ValidationException("기반 상태 값이 계약 규칙과 맞지 않아요.", Map.of("violations", issues));
    }
    return mutation.withGoalChanges(goalChanges);
  }

  private void checkStage(String path, StageState s, List<String> issues) {
    if (s.axis() == Axis.WEIGHT) {
      issues.add(path + ".axis must be a running stage axis");
    }
    if (s.currentStageNumber() < 1) {
      issues.add(path + ".currentStageNumber must be >= 1");
    }
    if (s.firstStageNumber() < 1) {
      issues.add(path + ".firstStageNumber must be >= 1");
    }
    if (s.weeklyCompletedRuns() < 0) {
      issues.add(path + ".weeklyCompletedRuns must be >= 0");
    }
    checkMonday(path + ".belongingWeek", s.belongingWeek(), issues);
    checkGoal(path + ".maintenanceGoal", s.maintenanceGoal(), issues);
    if (s.challengeGoal() != null) {
      checkGoal(path + ".challengeGoal", s.challengeGoal(), issues);
    }
    checkGoal(path + ".firstStageGoal", s.firstStageGoal(), issues);
    checkPace(path + ".targetPace", s.targetPace(), issues);
    if (s.maintenanceGoal().axis() != s.axis()) {
      issues.add(path + ".maintenanceGoal.axis must equal axis");
    }
    if (s.challengeGoal() != null && s.challengeGoal().axis() != s.axis()) {
      issues.add(path + ".challengeGoal.axis must equal axis");
    }
    if (s.firstStageGoal().axis() != s.axis()) {
      issues.add(path + ".firstStageGoal.axis must equal axis");
    }
    checkJourneyRef(path, "journeyId", s.journeyId(), "journeyKind", s.journeyKind(), issues);
    if (s.journeyKind() != null && !s.journeyKind().allows(s.axis())) {
      issues.add(path + ".journeyKind " + s.journeyKind() + " does not allow axis " + s.axis());
    }
  }

  // 1.6.0 여정(data-model 4-1절). 사용자당 진행 중 하나는 저장된 행과 합쳐 FoundationTransitions가 본다.
  private void checkJourney(String path, Journey j, List<String> issues) {
    if (j.axis() != Axis.DURATION && j.axis() != Axis.DISTANCE) {
      issues.add(path + ".axis must be DURATION or DISTANCE");
    } else if (!j.kind().allows(j.axis())) {
      issues.add(path + ".kind " + j.kind() + " does not allow axis " + j.axis());
    }
    checkGoal(path + ".fixedGoal", j.fixedGoal(), issues);
    checkGoal(path + ".finalGoal", j.finalGoal(), issues);
    if (j.fixedGoal().axis() != j.axis()) {
      issues.add(path + ".fixedGoal.axis must equal axis");
    }
    if (j.finalGoal().axis() != j.axis()) {
      issues.add(path + ".finalGoal.axis must equal axis");
    }
    if (j.stageCount() < 1 || j.stageCount() > 30) {
      issues.add(path + ".stageCount must be 1..30");
    }
    if ((j.endedAt() == null) != (j.endReason() == null)) {
      issues.add(path + ".endedAt and endReason must be set together");
    }
    if (j.endedAt() != null && j.endedAt().isBefore(j.startedAt())) {
      issues.add(path + ".endedAt must not be before startedAt");
    }
  }

  private void checkJourneyRef(
      String path,
      String idName,
      @Nullable UUID id,
      String kindName,
      @Nullable JourneyKind kind,
      List<String> issues) {
    if ((id == null) != (kind == null)) {
      issues.add(path + "." + idName + " and " + kindName + " must be set together");
    }
  }

  private GoalChange checkGoalChange(String path, GoalChange c, List<String> issues) {
    try {
      ZoneId.of(c.zoneId());
    } catch (RuntimeException e) {
      issues.add(path + ".zoneId must be an IANA zone id");
    }
    checkMonday(path + ".effectiveOn", c.effectiveOn(), issues);
    JsonNode previous =
        normalizeValue(path + ".previousValue", c.field(), c.previousValue(), issues);
    JsonNode next = normalizeValue(path + ".newValue", c.field(), c.newValue(), issues);
    return c.withPreviousValue(previous != null ? previous : c.previousValue())
        .withNewValue(next != null ? next : c.newValue());
  }

  @Nullable
  private JsonNode normalizeValue(
      String path, GoalChangeField field, JsonNode value, List<String> issues) {
    return switch (field) {
      case AXIS -> {
        if (value.isTextual()
            && Arrays.stream(Axis.values()).anyMatch(it -> it.name().equals(value.asText()))) {
          yield new TextNode(value.asText());
        }
        issues.add(path + " must be an Axis for AXIS");
        yield null;
      }
      case WEEKLY_FREQUENCY -> {
        if (value.isIntegralNumber()
            && value.canConvertToInt()
            && value.asInt() >= 1
            && value.asInt() <= 7) {
          yield new IntNode(value.asInt());
        }
        issues.add(path + " must be an integer 1..7 for WEEKLY_FREQUENCY");
        yield null;
      }
      case GOAL -> {
        Goal goal = value.isObject() ? toGoalOrNull(value) : null;
        if (goal == null) {
          issues.add(path + " must be a Goal for GOAL");
          yield null;
        }
        checkGoal(path, goal, issues);
        // DB에서 읽은 값과 같은 node 타입이 되도록 문자열로 한 번 왕복한다.
        yield roundTrip(goal);
      }
    };
  }

  @Nullable
  private Goal toGoalOrNull(JsonNode value) {
    try {
      return objectMapper.treeToValue(value, Goal.class);
    } catch (Exception e) {
      return null;
    }
  }

  @SneakyThrows
  private JsonNode roundTrip(Goal goal) {
    return objectMapper.readTree(objectMapper.writeValueAsString(goal));
  }

  private void checkMeasurement(String path, MeasurementResult m, List<String> issues) {
    if (m.sustainedMs() < 0) {
      issues.add(path + ".sustainedMs must be >= 0");
    }
    if (!Double.isFinite(m.distanceMeters()) || m.distanceMeters() < 0) {
      issues.add(path + ".distanceMeters must be >= 0");
    }
    Double pace = m.comfortablePaceSecPerKm();
    if (pace != null && (!Double.isFinite(pace) || pace <= 0)) {
      issues.add(path + ".comfortablePaceSecPerKm must be > 0");
    }
    Integer exertion = m.perceivedExertion();
    if (exertion != null && (exertion < 1 || exertion > 5)) {
      issues.add(path + ".perceivedExertion must be 1..5");
    }
    Long estimate = m.estimatedTargetTimeMs();
    if (estimate != null && estimate < 1) {
      issues.add(path + ".estimatedTargetTimeMs must be >= 1");
    }
    if (m.stageRuleVersion() != null && m.stageRuleVersion().isBlank()) {
      issues.add(path + ".stageRuleVersion must not be blank");
    }
    if (m.goal() != null) {
      checkGoal(path + ".goal", m.goal(), issues);
    }
  }

  private void checkReservation(String path, LadderReservation r, List<String> issues) {
    if (r.axis() == Axis.WEIGHT) {
      issues.add(path + ".axis must be a running stage axis");
    }
    if (r.goal() != null) {
      checkGoal(path + ".goal", r.goal(), issues);
      if (r.goal().axis() != r.axis()) {
        issues.add(path + ".goal.axis must equal axis");
      }
    }
    checkGoal(path + ".recommendedFirstGoal", r.recommendedFirstGoal(), issues);
    if (r.recommendedFirstGoal().axis() != r.axis()) {
      issues.add(path + ".recommendedFirstGoal.axis must equal axis");
    }
    if (r.selectedFirstGoal() != null) {
      checkGoal(path + ".selectedFirstGoal", r.selectedFirstGoal(), issues);
      // KEEP은 현재 stage 목표를 복사하므로 예약 축과 다를 수 있다.
      if (r.choice() != LadderChoice.KEEP && r.selectedFirstGoal().axis() != r.axis()) {
        issues.add(path + ".selectedFirstGoal.axis must equal axis");
      }
    }
    checkPace(path + ".recommendedPace", r.recommendedPace(), issues);
    if (r.startStageNumber() != null && r.startStageNumber() < 1) {
      issues.add(path + ".startStageNumber must be >= 1");
    }
    if (r.appliedWeek() != null) {
      checkMonday(path + ".appliedWeek", r.appliedWeek(), issues);
    }
    if (r.journeyKind() != null && !r.journeyKind().allows(r.axis())) {
      issues.add(path + ".journeyKind " + r.journeyKind() + " does not allow axis " + r.axis());
    }
  }

  private void checkHistory(String path, LadderHistory h, List<String> issues) {
    if (h.reason() == LadderReplacementReason.GOAL_CHANGE) {
      if ((h.goalChangeReservationId() == null) == (h.profileChangeId() == null)) {
        issues.add(path + " must have exactly one goal change basis");
      }
      if (h.profileChangeId() != null
          && h.referenceRunId() == null
          && h.referenceMeasurementId() == null) {
        issues.add(
            path + ".referenceRunId or referenceMeasurementId is required for a profile change");
      }
    } else if (h.profileChangeId() != null) {
      issues.add(path + ".profileChangeId is only allowed for GOAL_CHANGE");
    }
    if (h.newAxis() == Axis.WEIGHT) {
      issues.add(path + ".newAxis must be a running stage axis");
    }
    if (h.previousLastStageNumber() < 1) {
      issues.add(path + ".previousLastStageNumber must be >= 1");
    }
    if (h.newStartStageNumber() < 1) {
      issues.add(path + ".newStartStageNumber must be >= 1");
    }
    checkMonday(path + ".appliedWeek", h.appliedWeek(), issues);
    checkGoal(path + ".newGoal", h.newGoal(), issues);
    checkJourneyRef(
        path, "newJourneyId", h.newJourneyId(), "newJourneyKind", h.newJourneyKind(), issues);
    if (h.newJourneyKind() != null && !h.newJourneyKind().allows(h.newAxis())) {
      issues.add(
          path
              + ".newJourneyKind "
              + h.newJourneyKind()
              + " does not allow newAxis "
              + h.newAxis());
    }
    if (h.newGoal().axis() != h.newAxis()) {
      issues.add(path + ".newGoal.axis must equal newAxis");
    }
  }

  private void checkGoal(String path, Goal goal, List<String> issues) {
    goal.violations().forEach(it -> issues.add(path + ": " + it));
  }

  private void checkPace(String path, PaceRange pace, List<String> issues) {
    pace.violations().forEach(it -> issues.add(path + ": " + it));
  }

  private void checkMonday(String path, LocalDate date, List<String> issues) {
    if (date.getDayOfWeek() != DayOfWeek.MONDAY) {
      issues.add(path + " must be a Monday");
    }
  }

  private void checkUniqueIds(String path, List<UUID> ids, List<String> issues) {
    if (ids.size() != new HashSet<>(ids).size()) {
      issues.add(path + " ids must be unique");
    }
  }

  private static <T> List<UUID> ids(List<T> items, Function<T, UUID> id) {
    return items.stream().map(id).toList();
  }
}
