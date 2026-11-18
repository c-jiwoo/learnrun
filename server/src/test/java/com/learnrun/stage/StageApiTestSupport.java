package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.run.*;
import com.learnrun.shared.model.*;
import com.learnrun.stage.ladder.*;
import com.learnrun.stage.rule.*;
import com.learnrun.stage.weekly.*;
import com.learnrun.support.*;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import lombok.SneakyThrows;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

abstract class StageApiTestSupport extends ApiIntegrationTest {
  static final String LADDERS = "/api/v1/me/stage-ladders";
  static final String GUIDES = "/api/v1/me/weekly-run-guides";
  static final Instant APPLIED = Instant.parse("2026-10-12T02:00:00Z");
  static final Instant RUN_START = APPLIED.plusSeconds(60);
  static final Instant RUN_END = RUN_START.plusSeconds(1800);
  static final LocalDate WEEK = LocalDate.parse("2026-10-12");

  /** 3km/20분 측정(research §13)으로 만든 30분 늘리기 첫 여정. 1단계 3.97km, 최종 목표 5km. */
  static final long FIXED_MS = 1_800_000L;

  static final Goal GOAL = new Goal(Axis.DURATION, FIXED_MS, 3970.0, null, null, null);
  static final Goal JOURNEY_GOAL = new Goal(Axis.DURATION, FIXED_MS, 5000.0, null, null, null);
  // 1단계 목표 페이스(30분 ÷ 3.97km) ± 15초/km.
  static final PaceRange PACE =
      new PaceRange((double) FIXED_MS / 3970.0 - 15, (double) FIXED_MS / 3970.0 + 15);
  final OpenApiContractValidator stageContract =
      new OpenApiContractValidator(
          Path.of(
              System.getProperty(
                  "learnrun.stage.openapi.path",
                  "../specs/004-stage-progression/contracts/stage-api.yaml")));

  @SneakyThrows
  JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  @SneakyThrows
  MvcResult stageCall(
      TestAccount account, String method, String path, Object body, boolean validRequest) {
    var builder =
        MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(method), path);
    if (account != null) builder.header("Authorization", "Bearer " + account.accessToken());
    if (body != null)
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    var result = mockMvc.perform(builder).andReturn();
    if (validRequest) stageContract.assertValid(result);
    else stageContract.assertValidResponse(result);
    return result;
  }

  JsonNode ladderSync(TestAccount account, UUID mutation, StageLadderCreate... ladders) {
    var result =
        stageCall(
            account,
            "POST",
            LADDERS + ":sync",
            new StageLadderService.Request(mutation, List.of(ladders)),
            true);
    assertEquals(200, result.getResponse().getStatus(), json(result).toString());
    return json(result);
  }

  JsonNode guideSync(TestAccount account, UUID mutation, WeeklyRunGuideUpsert... guides) {
    var result =
        stageCall(
            account,
            "POST",
            GUIDES + ":sync",
            new WeeklyRunGuideService.Request(mutation, List.of(guides)),
            true);
    assertEquals(200, result.getResponse().getStatus());
    return json(result);
  }

  record Bootstrap(
      TestAccount account,
      UUID assessmentRun,
      MeasurementResult measurement,
      LadderReservation reservation,
      StageLadderCreate ladder,
      StageState stage) {}

  /** assessment run → 측정·AWAITING → 사다리 → APPLIED+StageState. 001 전이는 그대로 사용한다. */
  Bootstrap prepare(TestAccount account) {
    return prepare(account, true);
  }

  Bootstrap prepare(TestAccount account, boolean storePrerequisites) {
    return prepare(account, storePrerequisites, MeasurementConfiguration.COMFORTABLE);
  }

  Bootstrap prepare(
      TestAccount account, boolean storePrerequisites, MeasurementConfiguration configuration) {
    return prepare(account, storePrerequisites, configuration, LadderShape.EXTEND);
  }

  /** 첫 여정 사다리 모양. 기본은 3km/20분 측정의 30분 동안 3.97km 늘리기다. */
  record LadderShape(
      JourneyKind kind,
      Goal firstGoal,
      Goal journeyGoal,
      boolean intermediateGoal,
      PaceRange pace) {
    static final LadderShape EXTEND =
        new LadderShape(JourneyKind.EXTEND, GOAL, JOURNEY_GOAL, false, PACE);
  }

  Bootstrap prepare(
      TestAccount account,
      boolean storePrerequisites,
      MeasurementConfiguration configuration,
      LadderShape shape) {
    UUID run = UUID.randomUUID();
    assertRunApplied(account, run, "start", assessmentStart());
    assertRunApplied(account, run, "tracking", RunSamples.tracking());
    MeasurementResult m =
        FoundationSamples.measurement(run)
            .withAxis(Axis.DURATION)
            .withSustainedMs(1_200_000)
            .withDistanceMeters(3000.0)
            .withGoal(new Goal(Axis.DURATION, FIXED_MS, null, null, null, null))
            .withEstimatedTargetTimeMs(null)
            .withConfiguration(configuration);
    LadderReservation r =
        FoundationSamples.awaiting(m.id())
            .withAxis(Axis.DURATION)
            .withGoal(new Goal(Axis.DURATION, FIXED_MS, null, null, null, null))
            .withRecommendedFirstGoal(shape.firstGoal())
            .withRecommendedPace(shape.pace())
            .withJourneyKind(shape.kind());
    if (storePrerequisites) {
      var prepared =
          post(
              account,
              "/api/v1/me/foundation:sync",
              FoundationSamples.mutation(0)
                  .withMeasurements(List.of(m))
                  .withLadderReservations(List.of(r)));
      assertEquals(200, prepared.getResponse().getStatus());
    }
    UUID ladder = StageIds.ladder(account.userId(), r.id());
    var plan =
        JourneyLadder.create(
            new JourneyLadder.Input(
                shape.kind(),
                Axis.DURATION,
                FIXED_MS,
                null,
                shape.firstGoal(),
                shape.journeyGoal(),
                shape.pace()));
    var l =
        new StageLadderCreate(
            ladder,
            UUID.nameUUIDFromBytes(("journey:" + ladder).getBytes()),
            1,
            Axis.DURATION,
            shape.kind(),
            FIXED_MS,
            null,
            shape.kind() == JourneyKind.HOLD ? null : shape.journeyGoal().distanceMeters(),
            null,
            shape.journeyGoal(),
            shape.intermediateGoal(),
            StageLadderCreate.Source.FIRST_ASSESSMENT,
            null,
            r.id(),
            null,
            null,
            null,
            run,
            m.id(),
            1,
            shape.firstGoal(),
            plan.startVdot(),
            plan.firstGap(),
            shape.pace(),
            plan.maxStageNumber(),
            StageRules.VERSION,
            APPLIED,
            APPLIED);
    var stage =
        new StageState(
                1,
                APPLIED,
                Axis.DURATION,
                shape.firstGoal(),
                StageRules.step(l, 1).challengeGoal(),
                shape.pace(),
                ladder,
                1,
                shape.firstGoal(),
                m.id(),
                0,
                WEEK)
            .withJourneyId(l.journeyId())
            .withJourneyKind(l.kind());
    return new Bootstrap(account, run, m, r, l, stage);
  }

  Bootstrap bootstrap() {
    var b = prepare(createAccount());
    assertEquals(
        "APPLIED",
        ladderSync(b.account(), UUID.randomUUID(), b.ladder()).at("/results/0/status").asText());
    var r = FoundationSamples.applied(b.reservation(), b.ladder().id(), 1, APPLIED);
    var result =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(1)
                .withLadderReservations(List.of(r))
                .withStage(b.stage())
                .withJourneys(List.of(journey(b))));
    assertEquals(200, result.getResponse().getStatus(), json(result).toString());
    return b;
  }

  /** 사다리와 1:1인 001 여정 머리. 종류·축·고정값·여정 목표·단계 수가 사다리와 같다. */
  static Journey journey(Bootstrap b) {
    var l = b.ladder();
    return new Journey(
        l.journeyId(),
        l.kind(),
        l.axis(),
        new Goal(Axis.DURATION, l.fixedDurationMs(), null, null, null, null),
        l.journeyGoal(),
        l.id(),
        l.maxStageNumber(),
        JourneyStartBasis.MEASUREMENT,
        l.basisMeasurementId(),
        l.appliedAt(),
        null,
        null);
  }

  JsonNode runSync(TestAccount account, UUID id, String section, Object value) {
    var batch = RunSamples.batch(objectMapper, RunSamples.item(objectMapper, id, section, value));
    var result = post(account, "/api/v1/me/runs:sync", batch);
    assertEquals(200, result.getResponse().getStatus());
    return json(result);
  }

  void assertRunApplied(TestAccount account, UUID id, String section, Object value) {
    var result = runSync(account, id, section, value);
    assertEquals("APPLIED", result.at("/results/0/status").asText(), result.toString());
  }

  RunStart start(Bootstrap b, RunKind kind) {
    var target = StageRules.select(b.ladder(), 1, kind, null);
    return RunSamples.start(kind)
        .withStartedAt(RUN_START)
        .withCheckIn(null)
        .withAxis(Axis.DURATION)
        .withTargetDistanceMeters(null)
        .withLadderId(b.ladder().id())
        .withJourneyId(b.ladder().journeyId())
        .withJourneyKind(b.ladder().kind())
        .withCurrentStageNumber(1)
        .withSelectedStageNumber(1)
        .withChallengeStageNumber(target.challengeStageNumber())
        .withChallengeGoal(target.challengeGoal())
        .withTargetPace(target.paceRange())
        .withGoalSnapshot(
            new GoalSnapshot(
                GoalSnapshotKind.STAGE,
                target.goal(),
                b.ladder().id(),
                kind == RunKind.CHALLENGE ? 2 : 1,
                null,
                null));
  }

  UUID recognized(Bootstrap b, RunKind kind) {
    UUID id = UUID.randomUUID();
    assertRunApplied(b.account(), id, "start", start(b, kind));
    assertRunApplied(b.account(), id, "tracking", tracking(true));
    assertRunApplied(
        b.account(),
        id,
        "judgement",
        new Judgement(JudgementStatus.NOT_APPLICABLE, RUN_END.plusSeconds(30), false, true));
    return id;
  }

  WeeklyRunGuideUpsert guide(UUID... ids) {
    return new WeeklyRunGuideUpsert(
        WEEK, "Asia/Seoul", 3, Axis.DURATION, StageRules.slots(3), List.of(ids), null);
  }

  Tracking tracking(boolean completed) {
    return new Tracking(
        RUN_END,
        1800000,
        1790000,
        1790000L,
        completed,
        5000,
        358.0,
        List.of(),
        List.of(),
        List.of(),
        List.of(),
        null,
        List.of(),
        List.of(),
        null,
        List.of(),
        List.of(),
        TrackingEndReason.USER,
        List.of(),
        completed,
        completed ? RUN_END.minusSeconds(10) : null,
        true,
        "006-1",
        null,
        null);
  }

  /** RUN_START에 출발한 러닝의 report. 늘리기 여정이라 고정 시간 안 거리(tracking 거리 전체)를 함께 보낸다(FR-037). */
  Report report(boolean passed) {
    return report(passed, RUN_START.plus(Duration.ofMillis(FIXED_MS)));
  }

  /** 고정 시간(30분)에 닿은 시각이 {@code reachedAt}인 report. 고정 시간 안 거리는 tracking 거리 5km다. */
  Report report(boolean passed, Instant reachedAt) {
    return report(
        passed,
        new FixedTimeDistanceMeasurement(
            FIXED_MS, 5000.0, reachedAt, reachedAt.plusSeconds(10), "009-1"));
  }

  Report report(boolean passed, FixedTimeDistanceMeasurement fixedTimeDistance) {
    return new Report(
        null,
        passed ? 0.82 : 0.5,
        null,
        passed,
        null,
        null,
        null,
        "report-1.0.0",
        null,
        null,
        null,
        null,
        fixedTimeDistance);
  }

  /** 지금 여정을 끝내고 새 여정으로 바꾸는 데 필요한 값. {@code next}는 새 여정의 Bootstrap이다. */
  record JourneySwitch(
      Bootstrap previous,
      Bootstrap next,
      LadderReservation applied,
      LadderHistory history,
      Journey closed,
      Journey opened) {}

  /**
   * 재측정으로 여정을 바꿀 준비를 한다(FR-034, 001 T227). 측정·예약을 foundation에 올리고 새 여정(직전 + 1번, 스테이지 1)을 만든다. 측정 값이
   * 같아 1단계·칸도 첫 여정과 같다. 사다리 동기화와 스테이지 전환은 {@link #syncLadder}·{@link #switchMutation}으로 따로 보낸다.
   */
  JourneySwitch reassessment(Bootstrap b, Instant appliedAt, long baseRevision) {
    UUID measuredRun = UUID.randomUUID();
    assertRunApplied(b.account(), measuredRun, "start", assessmentStart());
    assertRunApplied(b.account(), measuredRun, "tracking", RunSamples.tracking());
    var m =
        b.measurement()
            .withId(UUID.randomUUID())
            .withRunId(measuredRun)
            .withType(MeasurementType.REASSESSMENT);
    var r = b.reservation().withId(UUID.randomUUID()).withMeasurementId(m.id());
    var prepared =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(baseRevision)
                .withMeasurements(List.of(m))
                .withLadderReservations(List.of(r)));
    assertEquals(200, prepared.getResponse().getStatus(), json(prepared).toString());
    UUID id = StageIds.ladder(b.account().userId(), r.id());
    var ladder =
        b.ladder()
            .withId(id)
            .withJourneyId(UUID.nameUUIDFromBytes(("journey:" + id).getBytes()))
            .withJourneyIndex(b.ladder().journeyIndex() + 1)
            .withSource(StageLadderCreate.Source.REASSESSMENT)
            .withPreviousLadderId(b.ladder().id())
            .withLadderReservationId(r.id())
            .withBasisRunId(measuredRun)
            .withBasisMeasurementId(m.id())
            .withCreatedAt(appliedAt)
            .withAppliedAt(appliedAt);
    var stage =
        b.stage()
            .withLadderId(id)
            .withJourneyId(ladder.journeyId())
            .withAssessmentId(m.id())
            .withCurrentStageNumber(1)
            .withMaintenanceGoal(GOAL)
            .withChallengeGoal(StageRules.step(ladder, 1).challengeGoal())
            .withTargetPace(PACE)
            .withReachedAt(appliedAt);
    var next = new Bootstrap(b.account(), measuredRun, m, r, ladder, stage);
    var opened = journey(next);
    var closed = journey(b).withEndedAt(appliedAt).withEndReason(JourneyEndReason.REASSESSMENT);
    var history =
        new LadderHistory(
            UUID.randomUUID(),
            b.ladder().id(),
            id,
            LadderReplacementReason.REASSESSMENT,
            measuredRun,
            null,
            appliedAt,
            appliedAt,
            WEEK,
            b.stage().currentStageNumber(),
            1,
            Axis.DURATION,
            GOAL,
            null,
            closed.id(),
            opened.id(),
            JourneyKind.EXTEND,
            m.id());
    var applied =
        FoundationSamples.applied(r, id, 1, appliedAt)
            .withSelectedAt(appliedAt)
            .withAppliedJourneyId(opened.id());
    return new JourneySwitch(b, next, applied, history, closed, opened);
  }

  void syncLadder(JourneySwitch s) {
    var result = ladderSync(s.next().account(), UUID.randomUUID(), s.next().ladder());
    assertEquals("APPLIED", result.at("/results/0/status").asText(), result.toString());
  }

  /** 예약 적용·이전 여정 종료·새 여정·전환 이력·새 스테이지 1을 한 번에 보내는 mutation. */
  FoundationMutation switchMutation(JourneySwitch s, long baseRevision, boolean bindReservation) {
    return FoundationSamples.mutation(baseRevision)
        .withStage(s.next().stage())
        .withLadderReservations(bindReservation ? List.of(s.applied()) : List.of())
        .withLadderHistory(List.of(s.history()))
        .withJourneys(List.of(s.closed(), s.opened()));
  }

  /** 사다리를 올리고 여정을 바꾼다. 응답 200을 확인한다. */
  void switchJourney(JourneySwitch s, long baseRevision) {
    syncLadder(s);
    var result =
        post(
            s.next().account(),
            "/api/v1/me/foundation:sync",
            switchMutation(s, baseRevision, true));
    assertEquals(200, result.getResponse().getStatus(), json(result).toString());
  }

  static RunStart assessmentStart() {
    return RunSamples.start(RunKind.ASSESSMENT)
        .withAxis(Axis.DURATION)
        .withTargetDistanceMeters(null)
        .withLadderId(null)
        .withCurrentStageNumber(null)
        .withSelectedStageNumber(null)
        .withChallengeStageNumber(null)
        .withChallengeGoal(null)
        .withTargetPace(null)
        .withGoalSnapshot(
            new GoalSnapshot(
                GoalSnapshotKind.ASSESSMENT,
                null,
                null,
                null,
                MeasurementConfiguration.COMFORTABLE,
                1200000L));
  }
}
