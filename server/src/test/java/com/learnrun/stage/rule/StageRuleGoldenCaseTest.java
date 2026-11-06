package com.learnrun.stage.rule;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.*;
import com.learnrun.run.*;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.model.*;
import com.learnrun.stage.RunKind;
import com.learnrun.stage.StageState;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.support.TestObjectMapper;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.*;
import lombok.SneakyThrows;
import org.junit.jupiter.api.*;

/** 공용 파일의 입력을 실제 Java 규칙에 넘긴다. 기대값으로 입력·결과를 만들지 않는다. */
class StageRuleGoldenCaseTest {
  private static final ObjectMapper M = TestObjectMapper.instance;
  private static final Instant EPOCH = Instant.parse("2026-10-19T00:00:00Z");
  private static final UUID LADDER = new UUID(0, 2);

  @TestFactory
  @SneakyThrows
  List<DynamicTest> goldenCases() {
    var root =
        M.readTree(
            Files.readString(
                Path.of(
                    System.getProperty(
                        "learnrun.stage.cases.path", "../shared/stage/stage-rule-cases.json"))));
    assertEquals("1.0.0", root.path("schemaVersion").asText());
    assertEquals(StageRules.VERSION, root.path("ruleVersion").asText());
    return StreamSupport.stream(root.path("cases").spliterator(), false)
        .map(
            c ->
                DynamicTest.dynamicTest(
                    c.path("id").asText(),
                    () -> {
                      assertFalse(c.path("fr").isEmpty());
                      var events = c.path("inputEvents");
                      JsonNode actual =
                          switch (events.get(0).path("type").asText()) {
                            case "createLadder" -> creation(events);
                            case "planWeek" -> weekly(events);
                            case "selectionState" -> selections(events);
                            case "judgementState" -> judgements(events);
                            default ->
                                throw new AssertionError("지원하지 않는 Golden 입력: " + events.get(0));
                          };
                      expected(c.path("expected"), actual, c.path("id").asText());
                    }))
        .toList();
  }

  private JsonNode creation(JsonNode events) {
    if (events.get(0).path("axis").asText().equals("WEIGHT")) {
      assertThrows(BusinessRuleException.class, () -> ladder(events.get(0)));
      return M.createObjectNode().put("rejected", true);
    }
    var l = ladder(events.get(0));
    var out = M.createObjectNode().put("maxStageNumber", l.maxStageNumber());
    ArrayNode steps = out.putArray("steps");
    for (int i = 1; i < events.size(); i++)
      steps.add(M.valueToTree(StageRules.step(l, events.get(i).path("stageNumber").asInt())));
    return out;
  }

  private JsonNode weekly(JsonNode events) {
    int n = events.get(0).path("weeklyFrequency").asInt();
    var out = M.createObjectNode();
    out.set("slotKinds", M.valueToTree(StageRules.slots(n)));
    var next = out.putArray("nextRuns");
    for (int i = 1; i < events.size(); i++) {
      int completed = events.get(i).path("completedRuns").asInt();
      next.add(
          M.createObjectNode()
              .put("nextSlotIndex", completed + 1)
              .put("defaultKind", StageRules.nextRun(n, completed).name()));
    }
    return out;
  }

  private JsonNode selections(JsonNode events) {
    var l = ladder(events.get(0));
    int current = events.get(0).path("currentStage").asInt();
    var out = M.createObjectNode();
    var selections = out.putArray("selections");
    for (int i = 1; i < events.size(); i++) {
      var e = events.get(i);
      if (e.path("type").asText().equals("selectionOptions")) {
        var options =
            M.createObjectNode()
                .put("defaultStage", "Current")
                .put("maxStageNumber", l.maxStageNumber());
        options.set(
            "selectableStages",
            M.valueToTree(IntStream.rangeClosed(l.firstStageNumber(), current).boxed().toList()));
        options.set(
            "defaultTarget",
            M.valueToTree(StageRules.select(l, current, RunKind.MAINTENANCE, null)));
        selections.add(options);
      } else {
        try {
          selections.add(
              M.valueToTree(
                  StageRules.select(
                      l,
                      current,
                      RunKind.valueOf(e.path("kind").asText()),
                      e.has("lowerStage") ? e.path("lowerStage").asInt() : null,
                      e.has("challengeTarget") ? e.path("challengeTarget").asInt() : null)));
        } catch (BusinessRuleException ex) {
          selections.add(
              M.createObjectNode().put("error", ex.getDetails().get("reason").toString()));
        }
      }
    }
    return out;
  }

  private JsonNode judgements(JsonNode events) {
    var input = events.get(0);
    var l = ladder(input);
    int current = input.path("currentStage").asInt();
    var step = StageRules.step(l, current);
    Set<UUID> ids = new LinkedHashSet<>();
    for (var id : input.path("recognizedRunIds")) ids.add(new UUID(0, id.asLong()));
    var state =
        new StageState(
            current,
            EPOCH,
            l.axis(),
            step.maintenanceGoal(),
            step.challengeGoal(),
            step.paceRange(),
            LADDER,
            l.firstStageNumber(),
            l.firstStageGoal(),
            new UUID(0, 3),
            ids.size(),
            LocalDate.parse("2026-10-19"));
    Map<UUID, Judgement> saved = new HashMap<>();
    var out = M.createObjectNode();
    var decisions = out.putArray("decisions");
    for (int i = 1; i < events.size(); i++) {
      var e = events.get(i);
      UUID id = new UUID(0, e.path("runId").asLong());
      RunKind kind = RunKind.valueOf(e.path("kind").asText());
      int started = e.path("startStage").asInt();
      int target = e.path("targetStage").asInt(started + 1);
      var goalStep = StageRules.step(l, kind == RunKind.CHALLENGE ? target : started);
      UUID runLadder = e.path("oldLadder").asBoolean() ? new UUID(0, 88) : LADDER;
      var start =
          RunSamples.start(kind)
              .withAxis(l.axis())
              .withLadderId(runLadder)
              .withTargetDistanceMeters(l.targetDistanceMeters())
              .withCurrentStageNumber(started)
              .withSelectedStageNumber(started)
              .withChallengeStageNumber(kind == RunKind.CHALLENGE ? target : null)
              .withChallengeGoal(kind == RunKind.CHALLENGE ? goalStep.maintenanceGoal() : null)
              .withTargetPace(goalStep.paceRange())
              .withBelongingWeek(state.belongingWeek())
              .withGoalSnapshot(
                  new GoalSnapshot(
                      GoalSnapshotKind.STAGE,
                      goalStep.maintenanceGoal(),
                      runLadder,
                      goalStep.stageNumber(),
                      null,
                      null));
      Tracking tracking = RunSamples.tracking().withCompleted(e.path("completed").asBoolean(true));
      Boolean passed =
          e.path("reportPassed").isNull() ? null : e.path("reportPassed").asBoolean(true);
      Report report =
          e.path("reportPresent").asBoolean(true) ? RunSamples.report().withPassed(passed) : null;
      var before =
          saved.getOrDefault(id, new Judgement(JudgementStatus.PENDING, null, false, null));
      var result =
          StageRules.judge(
              l,
              state,
              ids,
              id,
              start,
              tracking,
              report,
              before,
              Instant.parse(e.path("now").asText()));
      state = result.state();
      ids = new LinkedHashSet<>(result.recognized());
      saved.put(id, result.judgement());
      var d = M.createObjectNode();
      var j = result.judgement();
      d.put("status", j.status().name());
      d.set("recognized", M.valueToTree(j.stageRunRecognized()));
      d.put("promotionApplied", j.promotionApplied());
      d.set("finalizedAt", M.valueToTree(j.finalizedAt()));
      d.put("currentStage", state.currentStageNumber());
      d.put("reachedAt", state.reachedAt().toString());
      d.set("maintenanceGoal", M.valueToTree(state.maintenanceGoal()));
      d.set("challengeGoal", M.valueToTree(state.challengeGoal()));
      d.set("paceRange", M.valueToTree(state.targetPace()));
      d.put("weeklyCompletedRuns", state.weeklyCompletedRuns());
      d.set(
          "recognizedRunIds",
          M.valueToTree(ids.stream().map(UUID::getLeastSignificantBits).sorted().toList()));
      d.put("stateChanged", result.stateChanged());
      d.put("guideChanged", result.guideChanged());
      decisions.add(d);
    }
    return out;
  }

  @SneakyThrows
  private StageLadderCreate ladder(JsonNode e) {
    Goal goal = StageRules.clamp(M.treeToValue(e.path("firstGoal"), Goal.class));
    int first = e.path("firstStageNumber").asInt(1);
    var pace = M.treeToValue(e.path("firstPace"), PaceRange.class);
    return new StageLadderCreate(
        LADDER,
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
        new UUID(0, 4),
        null,
        null,
        null,
        null,
        new UUID(0, 3),
        first,
        goal,
        null,
        null,
        pace,
        StageRules.maximum(goal, first),
        StageRules.VERSION,
        EPOCH,
        EPOCH);
  }

  private static void expected(JsonNode expected, JsonNode actual, String path) {
    assertNotNull(actual, path);
    if (expected.isObject())
      expected
          .properties()
          .forEach(p -> expected(p.getValue(), actual.get(p.getKey()), path + "." + p.getKey()));
    else if (expected.isArray()) {
      assertEquals(expected.size(), actual.size(), path);
      for (int i = 0; i < expected.size(); i++)
        expected(expected.get(i), actual.get(i), path + "[" + i + "]");
    } else if (expected.isNumber()) {
      assertTrue(actual.isNumber(), path);
      assertEquals(0, expected.decimalValue().compareTo(actual.decimalValue()), path);
    } else assertEquals(expected, actual, path);
  }
}
