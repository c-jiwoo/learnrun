package com.learnrun.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.RunKind;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.springframework.lang.Nullable;

/** run 동기화 테스트 표본. 2026-10-12(월) 서울 07:00에 시작한 RECORD 5km 유지 달리기다. */
public final class RunSamples {
  public static final Instant STARTED_AT = Instant.parse("2026-10-11T22:00:00Z");
  public static final Instant ENDED_AT = Instant.parse("2026-10-11T22:30:00Z");
  public static final LocalDate MONDAY = LocalDate.parse("2026-10-12");
  public static final Goal GOAL = new Goal(Axis.RECORD, null, 5000.0, 1_800_000L, null, null);
  public static final PaceRange PACE = new PaceRange(360.0, 420.0);
  public static final UUID LADDER_ID = UUID.fromString("00000000-0000-4000-8000-00000000a001");

  /** 1.1.0에서 더한 tracking 필드. */
  public static final String[] TRACKING_1_1_0 = {
    "segments",
    "completed",
    "goalCompletedAt",
    "cadenceValid",
    "trackingRuleVersion",
    "intervalSummary",
    "fatigueEvaluation"
  };

  public static final String[] REPORT_1_1_0 = {
    "splitPaceCv", "improvement", "gapSource", "elevationProfile"
  };

  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

  private RunSamples() {}

  public static RunStart start() {
    return start(RunKind.MAINTENANCE);
  }

  public static RunStart start(RunKind kind) {
    return start(kind, STARTED_AT, defaultCheckIn(STARTED_AT), 65.0);
  }

  public static RunStart start(Instant startedAt) {
    return start(RunKind.MAINTENANCE, startedAt, defaultCheckIn(startedAt), 65.0);
  }

  public static RunStart start(double weightKg) {
    return start(RunKind.MAINTENANCE, STARTED_AT, defaultCheckIn(STARTED_AT), weightKg);
  }

  /** 시작 snapshot에 동의 참조를 넣는다. */
  public static RunStart start(
      Instant startedAt, @Nullable UUID aiConsentId, @Nullable UUID trainingConsentId) {
    return start(startedAt).withAiConsentId(aiConsentId).withTrainingConsentId(trainingConsentId);
  }

  public static RunStart start(
      RunKind kind, Instant startedAt, @Nullable CheckIn checkIn, double weightKg) {
    LocalDate localDate = startedAt.atZone(SEOUL).toLocalDate();
    return new RunStart(
        kind,
        new GoalSnapshot(GoalSnapshotKind.STAGE, GOAL, LADDER_ID, 3, null, null),
        RunMode.PHONE,
        startedAt,
        Axis.RECORD,
        5000.0,
        LADDER_ID,
        3,
        3,
        kind == RunKind.CHALLENGE ? 4 : null,
        kind == RunKind.CHALLENGE
            ? new Goal(Axis.RECORD, null, 5000.0, 1_750_000L, null, null)
            : null,
        PACE,
        "Asia/Seoul",
        localDate,
        localDate.with(DayOfWeek.MONDAY),
        weightKg,
        WeightSource.DEFAULT,
        PhonePosition.ARMBAND,
        checkIn,
        null,
        null,
        true);
  }

  private static CheckIn defaultCheckIn(Instant startedAt) {
    return new CheckIn(true, null, 2, startedAt, List.of("KNEE"));
  }

  public static Split split(int index) {
    return split(index, 360_000);
  }

  public static Split split(int index, long movingMs) {
    return new Split(index, 1000.0, movingMs, movingMs / 1000.0);
  }

  public static Tracking tracking() {
    return tracking(ENDED_AT, true);
  }

  public static Tracking tracking(@Nullable Instant endedAt, @Nullable Boolean completed) {
    return new Tracking(
        endedAt,
        1_800_000,
        1_790_000,
        null,
        null,
        5000.0,
        358.0,
        List.of(
            new RoutePoint(0, STARTED_AT, 37.5665, 126.978, 30.0, 5.0),
            new RoutePoint(1, STARTED_AT.plusSeconds(5), 37.5666, 126.9781, null, 4.0)),
        IntStream.range(0, 5).mapToObj(RunSamples::split).toList(),
        List.of(),
        List.of(new CadenceSample(0, STARTED_AT.plusSeconds(10), 168.0, CadenceSource.PHONE)),
        5000L,
        List.of(
            new Pause(STARTED_AT.plusSeconds(600), STARTED_AT.plusSeconds(610), PauseKind.AUTO)),
        List.of(new WeatherHour(STARTED_AT, 2.5, 270.0)),
        null,
        List.of(),
        List.of(),
        null,
        endedAt == null ? null : TrackingEndReason.GOAL,
        List.of(),
        completed,
        Boolean.TRUE.equals(completed) ? STARTED_AT.plusSeconds(1790) : null,
        true,
        "006-1",
        null,
        null);
  }

  public static TrackSegment segment(
      int seq, TrackSegmentKind kind, long fromSec, @Nullable Long toSec) {
    return new TrackSegment(
        seq,
        kind,
        STARTED_AT.plusSeconds(fromSec),
        toSec == null ? null : STARTED_AT.plusSeconds(toSec),
        kind == TrackSegmentKind.HEADWIND ? 90.0 : null,
        kind == TrackSegmentKind.HEADWIND ? 3.0 : null,
        false);
  }

  public static FatigueSignal fatigueSignal() {
    return new FatigueSignal(
        UUID.fromString("00000000-0000-4000-8000-0000000000f1"),
        FatigueSignalKind.FATIGUE,
        STARTED_AT.plusSeconds(1200),
        STARTED_AT.plusSeconds(1300),
        List.of("PACE_DROP"),
        Map.of("paceDropPct", 8.5),
        false,
        true,
        "008-1");
  }

  public static FatigueEvaluation fatigueEvaluation() {
    return new FatigueEvaluation(
        "008-1",
        true,
        null,
        false,
        List.of(),
        true,
        false,
        null,
        null,
        null,
        null,
        null,
        true,
        ENDED_AT.plusSeconds(5));
  }

  public static Report report() {
    return report(true, 0.04, null);
  }

  public static Report report(
      @Nullable Boolean passed, @Nullable Double splitPaceCv, @Nullable GapSource gapSource) {
    return new Report(
        3,
        0.82,
        null,
        passed,
        new CalorieEstimate(
            65.0, WeightSource.DEFAULT, 1_790_000, 358.0, "met-1", 330.0, ENDED_AT.plusSeconds(10)),
        new TargetDistanceMeasurement(
            5000.0, 1_790_000, STARTED_AT.plusSeconds(1790), ENDED_AT.plusSeconds(10), "009-1"),
        new Recommendation(RecommendationKind.MAINTENANCE, "KEEP_PACE", null, null),
        "009-1",
        splitPaceCv,
        new Improvement(ImprovementKind.VARIATION, "improvement.variation", Map.of("cv", 0.04)),
        gapSource,
        null);
  }

  public static Judgement judgement() {
    return judgement(JudgementStatus.PASSED);
  }

  public static Judgement judgement(JudgementStatus status) {
    return judgement(status, false);
  }

  public static Judgement judgement(JudgementStatus status, boolean promotionApplied) {
    boolean pending = status == JudgementStatus.PENDING;
    return new Judgement(
        status, pending ? null : ENDED_AT.plusSeconds(20), promotionApplied, pending ? null : true);
  }

  /** 직렬화한 payload. 1.0.0 payload를 만들 때는 {@link #dropFields}로 1.1.0 필드를 뺀다. */
  public static ObjectNode node(ObjectMapper mapper, Object value) {
    return mapper.valueToTree(value);
  }

  public static ObjectNode dropFields(ObjectNode node, String... names) {
    for (String name : names) node.remove(name);
    return node;
  }

  public static ObjectNode item(ObjectMapper mapper, UUID runId, String section, Object payload) {
    return item(mapper, runId, section, payload, 0);
  }

  public static ObjectNode item(
      ObjectMapper mapper, UUID runId, String section, Object payload, long baseRevision) {
    return item(mapper, runId, section, payload, baseRevision, UUID.randomUUID());
  }

  public static ObjectNode item(
      ObjectMapper mapper,
      UUID runId,
      String section,
      Object payload,
      long baseRevision,
      UUID mutationId) {
    ObjectNode node = mapper.createObjectNode();
    node.put("mutationId", mutationId.toString());
    node.put("runId", runId.toString());
    node.put("section", section);
    node.put("baseRevision", baseRevision);
    node.set("payload", payload instanceof ObjectNode o ? o : mapper.valueToTree(payload));
    return node;
  }

  public static ObjectNode batch(ObjectMapper mapper, ObjectNode... items) {
    return batch(mapper, "1.1.0", items);
  }

  public static ObjectNode batch(ObjectMapper mapper, String contractVersion, ObjectNode... items) {
    ObjectNode node = mapper.createObjectNode();
    node.put("contractVersion", contractVersion);
    node.putArray("items").addAll(List.of(items));
    return node;
  }
}
