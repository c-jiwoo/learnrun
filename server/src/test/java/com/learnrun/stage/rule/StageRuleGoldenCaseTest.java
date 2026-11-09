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
    assertEquals(StageRules.LEGACY_VERSION, root.path("ruleVersion").asText());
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

  /**
   * stage-2.0.0 케이스(vdotCases·worldRecordCases·journeyLadderCases). 앱 {@code
   * LadderCalculator}·{@code Vdot}·{@code WorldRecordLimit}과 같은 공용 파일을 읽고 같은 결과를 내야 한다.
   */
  @TestFactory
  @SneakyThrows
  List<DynamicTest> journeyCases() {
    var root = M.readTree(Files.readString(casesPath()));
    List<DynamicTest> tests = new ArrayList<>();
    for (String group : List.of("vdotCases", "worldRecordCases", "journeyLadderCases")) {
      assertFalse(root.path(group).isEmpty(), group);
      for (JsonNode c : root.path(group))
        tests.add(
            DynamicTest.dynamicTest(
                group + ":" + c.path("id").asText(),
                () -> {
                  assertFalse(c.path("fr").isEmpty());
                  String id = c.path("id").asText();
                  if (group.equals("journeyLadderCases")) journey(c.path("inputEvents"), c, id);
                  else results(c.path("inputEvents"), c.path("expected").path("results"), id);
                }));
    }
    return tests;
  }

  /** 서버 세계 기록표가 폰 표(공용 케이스의 표준 거리 한계)와 같고, 공용 케이스가 네 검사 종류를 모두 다룬다(T162). */
  @Test
  @SneakyThrows
  void worldRecordTableMatchesPhoneGolden() {
    var root = M.readTree(Files.readString(casesPath()));
    Set<String> types = new HashSet<>();
    JsonNode standard = null;
    for (var c : root.path("worldRecordCases")) {
      c.path("inputEvents").forEach(e -> types.add(e.path("type").asText()));
      if (c.path("id").asText().equals("world-record-standard-distances")) standard = c;
    }
    assertEquals(
        Set.of("minRecordMs", "maxDistanceMeters", "recordInRange", "distanceInRange"), types);
    assertNotNull(standard);
    var events = standard.path("inputEvents");
    var results = standard.path("expected").path("results");
    assertEquals(WorldRecordLimit.RECORDS.size(), events.size());
    for (int i = 0; i < events.size(); i++) {
      var record = WorldRecordLimit.RECORDS.get(i);
      assertEquals(events.get(i).path("distanceMeters").asDouble(), record.distanceMeters());
      assertEquals(results.get(i).asLong(), record.recordMs());
    }
  }

  private static void results(JsonNode events, JsonNode expected, String id) {
    assertEquals(expected.size(), events.size(), id);
    for (int i = 0; i < events.size(); i++) {
      var e = events.get(i);
      String path = id + "[" + i + "]";
      double tolerance = e.path("tolerance").asDouble(0);
      switch (e.path("type").asText()) {
        case "vdot" ->
            assertEquals(
                expected.get(i).asDouble(),
                Vdot.of(e.path("distanceMeters").asDouble(), e.path("durationMs").asDouble()),
                tolerance,
                path);
        case "distanceForVdot" -> {
          double vdot = e.path("vdot").asDouble();
          double duration = e.path("durationMs").asDouble();
          double distance = Vdot.distanceFor(vdot, duration);
          assertEquals(expected.get(i).asDouble(), distance, tolerance, path);
          assertEquals(vdot, Vdot.of(distance, duration), Vdot.TOLERANCE, path);
        }
        case "durationForVdot" -> {
          double vdot = e.path("vdot").asDouble();
          double distance = e.path("distanceMeters").asDouble();
          double duration = Vdot.durationFor(vdot, distance);
          assertEquals(expected.get(i).asDouble(), duration, tolerance, path);
          assertEquals(vdot, Vdot.of(distance, duration), Vdot.TOLERANCE, path);
        }
        case "minRecordMs" ->
            assertEquals(
                expected.get(i).asDouble(),
                WorldRecordLimit.minRecordMs(e.path("distanceMeters").asDouble()),
                tolerance,
                path);
        case "maxDistanceMeters" ->
            assertEquals(
                expected.get(i).asDouble(),
                WorldRecordLimit.maxDistanceMeters(e.path("durationMs").asDouble()),
                tolerance,
                path);
        case "recordInRange" ->
            assertEquals(
                expected.get(i).asBoolean(),
                WorldRecordLimit.recordInRange(
                    e.path("distanceMeters").asDouble(), e.path("recordMs").asDouble()),
                path);
        case "distanceInRange" ->
            assertEquals(
                expected.get(i).asBoolean(),
                WorldRecordLimit.distanceInRange(
                    e.path("durationMs").asDouble(), e.path("distanceMeters").asDouble()),
                path);
        default -> throw new AssertionError("지원하지 않는 Golden 입력: " + e);
      }
    }
  }

  @SneakyThrows
  private static void journey(JsonNode events, JsonNode c, String id) {
    var e = events.get(0);
    assertEquals("createJourney", e.path("type").asText(), id);
    var input =
        new JourneyLadder.Input(
            com.learnrun.stage.JourneyKind.valueOf(e.path("kind").asText()),
            Axis.valueOf(e.path("axis").asText()),
            e.path("fixedDurationMs").isNull() ? null : e.path("fixedDurationMs").asLong(),
            e.path("targetDistanceMeters").isNull()
                ? null
                : e.path("targetDistanceMeters").asDouble(),
            M.treeToValue(e.path("firstStageGoal"), Goal.class),
            e.path("journeyGoal").isNull()
                ? null
                : M.treeToValue(e.path("journeyGoal"), Goal.class),
            M.treeToValue(e.path("firstPaceRange"), PaceRange.class));
    var expected = c.path("expected");
    if (expected.has("rejected")) {
      assertEquals("INTERMEDIATE_GOAL_REQUIRED", expected.path("rejected").asText(), id);
      assertThrows(JourneyLadder.UnreachableException.class, () -> JourneyLadder.create(input), id);
      return;
    }
    var plan = JourneyLadder.create(input);
    var actual = M.createObjectNode().put("maxStageNumber", plan.maxStageNumber());
    actual.put("firstGap", plan.firstGap());
    actual.set("startVdot", M.valueToTree(plan.startVdot()));
    actual.set("journeyGoal", M.valueToTree(plan.journeyGoal()));
    ArrayNode steps = actual.putArray("steps");
    for (int i = 1; i < events.size(); i++) {
      assertEquals("stepAt", events.get(i).path("type").asText(), id);
      steps.add(M.valueToTree(JourneyLadder.step(plan, events.get(i).path("stageNumber").asInt())));
    }
    approximately(expected, actual, id, false);
  }

  /** 목표는 그대로, firstGap·startVdot·paceRange는 1e-6 안에서 비교한다(schemaNotes.journeyLadderCases). */
  private static void approximately(
      JsonNode expected, JsonNode actual, String path, boolean loose) {
    assertNotNull(actual, path);
    if (expected.isObject())
      expected
          .properties()
          .forEach(
              p ->
                  approximately(
                      p.getValue(),
                      actual.get(p.getKey()),
                      path + "." + p.getKey(),
                      loose || LOOSE.contains(p.getKey())));
    else if (expected.isArray()) {
      assertEquals(expected.size(), actual.size(), path);
      for (int i = 0; i < expected.size(); i++)
        approximately(expected.get(i), actual.get(i), path + "[" + i + "]", loose);
    } else if (expected.isNumber()) {
      assertTrue(actual.isNumber(), path);
      if (loose) assertEquals(expected.asDouble(), actual.asDouble(), 1e-6, path);
      else assertEquals(0, expected.decimalValue().compareTo(actual.decimalValue()), path);
    } else assertEquals(expected, actual, path);
  }

  private static final Set<String> LOOSE = Set.of("firstGap", "startVdot", "paceRange");

  private static Path casesPath() {
    return Path.of(
        System.getProperty("learnrun.stage.cases.path", "../shared/stage/stage-rule-cases.json"));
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
        StageRules.LEGACY_VERSION,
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
