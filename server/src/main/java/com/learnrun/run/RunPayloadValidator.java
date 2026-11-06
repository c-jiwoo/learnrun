package com.learnrun.run;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.contract.ContractVersion;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * run payload 검사(openapi run schema, data-model 5·6·12·16·17절).
 *
 * <ul>
 *   <li>{@link #validate}: 상태와 무관한 형식·값 검사. 위반은 400이고 batch 전체를 받지 않는다.
 *   <li>check*Change, {@link #checkAgainstStart}: 저장된 값과 비교하는 전이 검사. 위반은 409(확정 값 변경)나 422다.
 * </ul>
 */
@Component
public class RunPayloadValidator {
  /** 워치 값이 Health Connect 표본을 대체하는 시각 간격(013 WatchSampleMerge와 같다). */
  private static final Duration SAME_TIME = Duration.ofSeconds(1);

  public static final int MAX_ITEMS = 100;
  public static final int MAX_ELEVATION_POINTS = 4000;

  /**
   * 1.1.0에서 더한 영역별 최상위 필드. 1.0.0 payload에는 없다. start 영역의 1.1.0 필드(autoPause)는 자동 일시정지
   * 제거(2026-11-06)로 없어져 start는 1.0.0과 같다.
   */
  public static final Set<String> TRACKING_1_1_0 =
      Set.of(
          "segments",
          "completed",
          "goalCompletedAt",
          "cadenceValid",
          "trackingRuleVersion",
          "fatigueEvaluation");

  public static final Set<String> REPORT_1_1_0 =
      Set.of("splitPaceCv", "improvement", "gapSource", "elevationProfile");

  /** 1.6.0에서 더한 start 선택 필드. 1.6.0 전 run에는 없다. */
  public static final Set<String> START_1_6_0 =
      Set.of("stageRuleVersion", "journeyId", "journeyKind");

  /** 1.6.0에서 더한 tracking·report·recommendation 선택 필드. 1.6.0 전 payload에는 없다. */
  public static final Set<String> TRACKING_1_6_0 = Set.of("maxContinuousDistanceMeters");

  public static final Set<String> REPORT_1_6_0 = Set.of("fixedTimeDistanceMeasurement");

  public static final Set<String> RECOMMENDATION_1_6_0 = Set.of("levelGuidance");

  /** payload에 recommendation.levelGuidance 키가 있었는지를 {@link RunPayload#present()}에 남기는 이름. */
  static final String RECOMMENDATION_LEVEL_GUIDANCE = "recommendation.levelGuidance";

  /** 결과 수준 안내의 스테이지 번호 상한(여정 안 번호 1~30). */
  private static final int MAX_JOURNEY_STAGE = 30;

  /** run record에서 키가 빠져도 되는 선택 필드. 나머지는 null 허용이어도 키가 있어야 한다. */
  private static final Map<Class<?>, Set<String>> OPTIONAL_FIELDS =
      Map.of(
          RunStart.class,
          START_1_6_0,
          CheckIn.class,
          Set.of("painAreas"),
          Tracking.class,
          union(TRACKING_1_1_0, TRACKING_1_6_0),
          Report.class,
          union(REPORT_1_1_0, REPORT_1_6_0),
          Recommendation.class,
          RECOMMENDATION_1_6_0,
          CadenceSample.class,
          Set.of("estimated"));

  private static final RecordComponent[] TRACKING_PROPERTIES = Tracking.class.getRecordComponents();

  private final ObjectMapper mapper;

  public RunPayloadValidator(ObjectMapper objectMapper) {
    this.mapper =
        objectMapper
            .copy()
            .enable(
                DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
  }

  public List<ParsedMutation> validate(RunBatch batch) {
    List<String> issues = new ArrayList<>();
    if (!ContractVersion.isSupported(batch.contractVersion())) {
      issues.add("contractVersion must be one of " + ContractVersion.SUPPORTED);
    }
    if (batch.items().isEmpty() || batch.items().size() > MAX_ITEMS) {
      issues.add("items must have 1.." + MAX_ITEMS + " entries");
    }
    if (!issues.isEmpty()) throw fail(issues);
    List<ParsedMutation> parsed = new ArrayList<>();
    for (int i = 0; i < batch.items().size(); i++) {
      RunMutation item = batch.items().get(i);
      String path = "items[" + i + "]";
      if (item.baseRevision() < 0) issues.add(path + ".baseRevision must be >= 0");
      RunPayload payload = parse(item.section(), item.payload(), path + ".payload", issues);
      if (payload != null) parsed.add(new ParsedMutation(item, payload));
    }
    if (!issues.isEmpty()) throw fail(issues);
    return parsed;
  }

  @Nullable
  @SneakyThrows
  private RunPayload parse(RunSection section, JsonNode node, String path, List<String> issues) {
    if (!node.isObject()) {
      issues.add(path + " must be an object");
      return null;
    }
    Class<?> type =
        switch (section) {
          case START -> RunStart.class;
          case TRACKING -> Tracking.class;
          case REPORT -> Report.class;
          case JUDGEMENT -> Judgement.class;
        };
    Object value;
    try {
      value = mapper.treeToValue(node, type);
    } catch (JsonMappingException e) {
      issues.add(path + jsonPath(e) + ": " + firstLine(e.getOriginalMessage()));
      return null;
    }
    int before = issues.size();
    checkPresence(node, type, path, issues);
    if (issues.size() > before) return null;
    Set<String> present = new LinkedHashSet<>();
    node.fieldNames().forEachRemaining(present::add);
    // recommendation은 통째로 오지만 levelGuidance는 1.6.0 선택 키라 있었는지 따로 남긴다.
    JsonNode recommendation = node.get("recommendation");
    if (recommendation != null && recommendation.has("levelGuidance")) {
      present.add(RECOMMENDATION_LEVEL_GUIDANCE);
    }
    return switch (value) {
      case RunStart s -> {
        RunStart start = normalize(s);
        checkStart(path, start, issues);
        yield new StartPayload(start, present);
      }
      case Tracking t -> {
        Tracking tracking = normalize(t);
        checkTracking(path, tracking, issues);
        yield new TrackingPayload(tracking, present);
      }
      case Report r -> {
        checkReport(path, r, issues);
        yield new ReportPayload(r, present);
      }
      case Judgement j -> {
        checkJudgement(path, j, issues);
        yield new JudgementPayload(j, present);
      }
      default -> throw new IllegalStateException("unexpected payload type");
    };
  }

  // 1.0.0 painArea는 한 항목짜리 painAreas로 읽는다(data-model 12절).
  private static RunStart normalize(RunStart start) {
    CheckIn checkIn = start.checkIn();
    if (checkIn == null) return start;
    if (checkIn.pain() && checkIn.painArea() != null && checkIn.painAreas().isEmpty()) {
      return start.withCheckIn(checkIn.withPainAreas(List.of(checkIn.painArea())));
    }
    return start;
  }

  // 종료 기록의 열린 pause는 endedAt으로 닫는다(data-model 5절).
  private static Tracking normalize(Tracking tracking) {
    Instant endedAt = tracking.endedAt();
    if (endedAt == null) return tracking;
    if (tracking.pauses().stream().noneMatch(it -> it.endedAt() == null)) return tracking;
    return tracking.withPauses(
        tracking.pauses().stream()
            .map(it -> it.endedAt() == null ? it.withEndedAt(endedAt) : it)
            .toList());
  }

  /**
   * required 키 검사. Jackson은 record의 null 허용 구성 요소가 빠져도 null로 채우므로 키가 있는지 따로 본다. run record는 {@link
   * #OPTIONAL_FIELDS}에 없는 키가 모두 required이고, {@code @Nullable}이 없는 구성 요소는 null 값도 받지 않는다.
   */
  private void checkPresence(JsonNode node, Class<?> type, String path, List<String> issues) {
    if (!type.isRecord()) return;
    Set<String> optional = optionalFields(type);
    for (RecordComponent component : type.getRecordComponents()) {
      String name = component.getName();
      JsonNode child = node.get(name);
      if (child == null) {
        if (!optional.contains(name)) issues.add(path + "." + name + " is required");
      } else if (child.isNull()) {
        if (!isNullable(component)) issues.add(path + "." + name + " must not be null");
      } else {
        descend(child, component.getGenericType(), path + "." + name, issues);
      }
    }
  }

  private static Set<String> optionalFields(Class<?> type) {
    if (type.getPackageName().equals(RunPayloadValidator.class.getPackageName())) {
      return OPTIONAL_FIELDS.getOrDefault(type, Set.of());
    }
    // 다른 패키지 record(공통 타입)는 null 허용 필드를 생략할 수 있다.
    Set<String> optional = new HashSet<>();
    for (RecordComponent component : type.getRecordComponents()) {
      if (isNullable(component)) optional.add(component.getName());
    }
    return optional;
  }

  private static boolean isNullable(RecordComponent component) {
    return !component.getType().isPrimitive()
        && component.getAccessor().isAnnotationPresent(Nullable.class);
  }

  private void descend(JsonNode node, Type type, String path, List<String> issues) {
    if (node.isNull()) return;
    if (type instanceof ParameterizedType parameterized
        && parameterized.getRawType() == List.class) {
      Type element = parameterized.getActualTypeArguments()[0];
      int i = 0;
      for (JsonNode e : node) {
        // 계약의 목록 원소는 null을 허용하지 않는다. 넘기면 뒤 검사에서 NPE(500)가 난다.
        if (e.isNull()) issues.add(path + "[" + i + "] must not be null");
        descend(e, element, path + "[" + i + "]", issues);
        i++;
      }
    } else if (type instanceof ParameterizedType parameterized
        && parameterized.getRawType() == Map.class
        && node.isObject()) {
      // 계약의 Map 값은 number라 null을 허용하지 않는다. 넘기면 뒤 검사에서 NPE(500)가 난다.
      Type value = parameterized.getActualTypeArguments()[1];
      for (Map.Entry<String, JsonNode> e : node.properties()) {
        String at = path + "." + e.getKey();
        if (e.getValue().isNull()) issues.add(at + " must not be null");
        descend(e.getValue(), value, at, issues);
      }
    } else if (type instanceof Class<?> cls
        && cls.isRecord()
        && cls.getPackageName().startsWith("com.learnrun")
        && node.isObject()) {
      checkPresence(node, cls, path, issues);
    }
  }

  private void checkStart(String path, RunStart s, List<String> issues) {
    ZoneId zone;
    try {
      zone = ZoneId.of(s.zoneId());
    } catch (RuntimeException e) {
      zone = null;
    }
    if (zone == null) {
      issues.add(path + ".zoneId must be an IANA zone id");
    } else {
      LocalDate local = s.startedAt().atZone(zone).toLocalDate();
      if (!s.localDate().equals(local)) {
        issues.add(path + ".localDate must be the startedAt date in zoneId");
      }
      if (!s.belongingWeek()
          .equals(s.localDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))) {
        issues.add(path + ".belongingWeek must be the Monday of localDate");
      }
    }
    if (!Double.isFinite(s.weightKg()) || s.weightKg() <= 0) {
      issues.add(path + ".weightKg must be > 0");
    }
    positive(path + ".targetDistanceMeters", s.targetDistanceMeters(), issues);
    if (s.axis() == Axis.RECORD && s.targetDistanceMeters() == null) {
      issues.add(path + ".targetDistanceMeters is required for RECORD");
    }
    // 1.6.0 run(여정이나 스테이지 규칙 버전이 있는 run)의 거리 고정은 목표 거리가 필수다. 1.6.0 전 DISTANCE run은 이전처럼 받는다.
    boolean contract160 = s.journeyKind() != null || s.stageRuleVersion() != null;
    if (contract160 && s.axis() == Axis.DISTANCE && s.targetDistanceMeters() == null) {
      issues.add(path + ".targetDistanceMeters is required for DISTANCE");
    }
    checkStartJourney(path, s, issues);
    atLeast(path + ".currentStageNumber", s.currentStageNumber(), 1, issues);
    atLeast(path + ".selectedStageNumber", s.selectedStageNumber(), 1, issues);
    atLeast(path + ".challengeStageNumber", s.challengeStageNumber(), 1, issues);
    Goal challengeGoal = s.challengeGoal();
    if (challengeGoal != null) {
      goal(path + ".challengeGoal", challengeGoal, issues);
      if (challengeGoal.axis() != s.axis()) {
        issues.add(path + ".challengeGoal.axis must equal axis");
      }
    }
    if (s.targetPace() != null) pace(path + ".targetPace", s.targetPace(), issues);
    if (s.stageRuleVersion() != null && s.stageRuleVersion().isBlank()) {
      issues.add(path + ".stageRuleVersion must not be blank");
    }
    if (s.kind() == RunKind.ASSESSMENT) {
      if (s.goalSnapshot().kind() != GoalSnapshotKind.ASSESSMENT) {
        issues.add(path + ".goalSnapshot.kind must be ASSESSMENT for ASSESSMENT");
      }
      if (s.ladderId() != null
          || s.currentStageNumber() != null
          || s.selectedStageNumber() != null) {
        issues.add(
            path + " ladderId·currentStageNumber·selectedStageNumber must be null for ASSESSMENT");
      }
    } else {
      if (s.goalSnapshot().kind() != GoalSnapshotKind.STAGE) {
        issues.add(path + ".goalSnapshot.kind must be STAGE for " + s.kind());
      }
      if (s.ladderId() == null) issues.add(path + ".ladderId is required for stage runs");
      if (s.currentStageNumber() == null) {
        issues.add(path + ".currentStageNumber is required for stage runs");
      }
      if (s.selectedStageNumber() == null) {
        issues.add(path + ".selectedStageNumber is required for stage runs");
      }
    }
    if (s.kind() == RunKind.CHALLENGE) {
      if (s.challengeStageNumber() == null) {
        issues.add(path + ".challengeStageNumber is required for CHALLENGE");
      }
      if (s.challengeGoal() == null) issues.add(path + ".challengeGoal is required for CHALLENGE");
    }
    if (s.mode() == RunMode.PHONE && s.phonePosition() == null) {
      issues.add(path + ".phonePosition is required for PHONE");
    }
    checkGoalSnapshot(path + ".goalSnapshot", s.goalSnapshot(), issues);
    if (s.checkIn() != null) checkCheckIn(path + ".checkIn", s.checkIn(), issues);
  }

  // 여정 필드는 함께 채우거나 함께 비운다. 측정 run은 여정이 없고, 여정 종류는 축과 맞아야 한다(data-model 4-1·6절).
  private static void checkStartJourney(String path, RunStart s, List<String> issues) {
    if ((s.journeyId() == null) != (s.journeyKind() == null)) {
      issues.add(path + " journeyId·journeyKind must be both set or both null");
    }
    if (s.kind() == RunKind.ASSESSMENT && (s.journeyId() != null || s.journeyKind() != null)) {
      issues.add(path + " journeyId·journeyKind must be null for ASSESSMENT");
    }
    JourneyKind kind = s.journeyKind();
    if (kind != null && !kind.allows(s.axis())) {
      issues.add(path + ".axis " + s.axis() + " is not allowed for journeyKind " + kind);
    }
  }

  private void checkGoalSnapshot(String path, GoalSnapshot g, List<String> issues) {
    if (g.goal() != null) goal(path + ".goal", g.goal(), issues);
    atLeast(path + ".stageNumber", g.stageNumber(), 1, issues);
    atLeast(path + ".safetyLimitMs", g.safetyLimitMs(), 1, issues);
    switch (g.kind()) {
      case STAGE -> {
        if (g.ladderId() == null || g.stageNumber() == null || g.goal() == null) {
          issues.add(path + " ladderId·stageNumber·goal are required for STAGE");
        }
        if (g.assessmentConfiguration() != null || g.safetyLimitMs() != null) {
          issues.add(path + " assessmentConfiguration·safetyLimitMs must be null for STAGE");
        }
      }
      case ASSESSMENT -> {
        if (g.assessmentConfiguration() == null || g.safetyLimitMs() == null) {
          issues.add(path + " assessmentConfiguration·safetyLimitMs are required for ASSESSMENT");
        }
        if (g.ladderId() != null || g.stageNumber() != null) {
          issues.add(path + " ladderId·stageNumber must be null for ASSESSMENT");
        }
      }
    }
  }

  private void checkCheckIn(String path, CheckIn c, List<String> issues) {
    if (c.fatigue() < 1 || c.fatigue() > 5) issues.add(path + ".fatigue must be 1..5");
    unique(path + ".painAreas", c.painAreas(), issues);
    if (!c.pain() && (!c.painAreas().isEmpty() || c.painArea() != null)) {
      issues.add(path + ".painAreas must be empty when pain=false");
    }
  }

  private void checkTracking(String path, Tracking t, List<String> issues) {
    if (t.elapsedMs() < 0) issues.add(path + ".elapsedMs must be >= 0");
    if (t.movingMs() < 0) issues.add(path + ".movingMs must be >= 0");
    if (t.movingMs() > t.elapsedMs()) issues.add(path + ".movingMs must be <= elapsedMs");
    atLeast(path + ".maxContinuousMovingMs", t.maxContinuousMovingMs(), 0, issues);
    nonNegative(path + ".distanceMeters", t.distanceMeters(), issues);
    nonNegative(path + ".maxContinuousDistanceMeters", t.maxContinuousDistanceMeters(), issues);
    if (t.maxContinuousDistanceMeters() != null
        && t.maxContinuousDistanceMeters() > t.distanceMeters()) {
      issues.add(path + ".maxContinuousDistanceMeters must be <= distanceMeters");
    }
    positive(path + ".averagePaceSecPerKm", t.averagePaceSecPerKm(), issues);
    atLeast(path + ".stepCount", t.stepCount(), 0, issues);

    samples(path + ".routePoints", t.routePoints(), RoutePoint::seq, RoutePoint::at, issues);
    for (int i = 0; i < t.routePoints().size(); i++) {
      RoutePoint p = t.routePoints().get(i);
      String at = path + ".routePoints[" + i + "]";
      if (!Double.isFinite(p.latitude()) || p.latitude() < -90.0 || p.latitude() > 90.0) {
        issues.add(at + ".latitude must be -90..90");
      }
      if (!Double.isFinite(p.longitude()) || p.longitude() < -180.0 || p.longitude() > 180.0) {
        issues.add(at + ".longitude must be -180..180");
      }
      if (p.altitudeMeters() != null && !Double.isFinite(p.altitudeMeters())) {
        issues.add(at + ".altitudeMeters must be finite");
      }
      nonNegative(at + ".accuracyMeters", p.accuracyMeters(), issues);
    }
    checkSplits(path + ".splits", t.splits(), issues);
    checkSplits(path + ".gapSplits", t.gapSplits(), issues);
    samples(
        path + ".cadenceSamples",
        t.cadenceSamples(),
        CadenceSample::seq,
        CadenceSample::at,
        issues);
    for (int i = 0; i < t.cadenceSamples().size(); i++) {
      nonNegative(path + ".cadenceSamples[" + i + "].spm", t.cadenceSamples().get(i).spm(), issues);
    }
    List<HeartRateSample> hr = t.heartRateSamples();
    if (hr != null) {
      samples(path + ".heartRateSamples", hr, HeartRateSample::seq, HeartRateSample::at, issues);
      for (int i = 0; i < hr.size(); i++) {
        if (hr.get(i).bpm() < 1) issues.add(path + ".heartRateSamples[" + i + "].bpm must be >= 1");
      }
    }
    for (int i = 0; i < t.pauses().size(); i++) {
      Pause p = t.pauses().get(i);
      ordered(path + ".pauses[" + i + "]", p.startedAt(), p.endedAt(), issues);
      if (i > 0 && p.startedAt().isBefore(t.pauses().get(i - 1).startedAt())) {
        issues.add(path + ".pauses[" + i + "] must not start before the previous pause");
      }
    }
    for (int i = 0; i < t.weather().size(); i++) {
      WeatherHour w = t.weather().get(i);
      nonNegative(path + ".weather[" + i + "].windSpeedMps", w.windSpeedMps(), issues);
      degrees(path + ".weather[" + i + "].windDirectionDegrees", w.windDirectionDegrees(), issues);
    }
    unique(
        path + ".fatigueSignals ids",
        t.fatigueSignals().stream().map(FatigueSignal::id).toList(),
        issues);
    for (int i = 0; i < t.fatigueSignals().size(); i++) {
      FatigueSignal s = t.fatigueSignals().get(i);
      ordered(path + ".fatigueSignals[" + i + "]", s.startedAt(), s.endedAt(), issues);
      if (s.evidence().values().stream().anyMatch(v -> !Double.isFinite(v))) {
        issues.add(path + ".fatigueSignals[" + i + "].evidence values must be finite");
      }
    }
    checkSegments(path + ".segments", t.segments(), t.endedAt(), issues);
    if (t.fatigueEvaluation() != null) {
      checkFatigueEvaluation(path + ".fatigueEvaluation", t.fatigueEvaluation(), issues);
    }
  }

  private void checkSplits(String path, List<Split> splits, List<String> issues) {
    unique(path + " index", splits.stream().map(Split::index).toList(), issues);
    for (int i = 0; i < splits.size(); i++) {
      Split s = splits.get(i);
      if (s.index() < 0) issues.add(path + "[" + i + "].index must be >= 0");
      nonNegative(path + "[" + i + "].distanceMeters", s.distanceMeters(), issues);
      if (s.movingMs() < 0) issues.add(path + "[" + i + "].movingMs must be >= 0");
      positive(path + "[" + i + "].paceSecPerKm", s.paceSecPerKm(), issues);
    }
  }

  // TrackSegment: seq unique, 시각 역전 금지, 같은 kind끼리 겹치지 않음, 열린 구간은 진행 중 run에서만(data-model 17절).
  private void checkSegments(
      String path,
      List<TrackSegment> segments,
      @Nullable Instant trackingEndedAt,
      List<String> issues) {
    unique(path + " seq", segments.stream().map(TrackSegment::seq).toList(), issues);
    for (int i = 0; i < segments.size(); i++) {
      TrackSegment s = segments.get(i);
      String at = path + "[" + i + "]";
      if (s.seq() < 0) issues.add(at + ".seq must be >= 0");
      ordered(at, s.startedAt(), s.endedAt(), issues);
      if (s.endedAt() == null && trackingEndedAt != null) {
        issues.add(at + ".endedAt is required after the run ended");
      }
      if (s.headingDegrees() != null) degrees(at + ".headingDegrees", s.headingDegrees(), issues);
      nonNegative(at + ".headwindMps", s.headwindMps(), issues);
      if (s.kind() != TrackSegmentKind.HEADWIND
          && (s.headingDegrees() != null || s.headwindMps() != null)) {
        issues.add(at + " headingDegrees·headwindMps are only for HEADWIND");
      }
    }
    Map<TrackSegmentKind, List<TrackSegment>> byKind = new LinkedHashMap<>();
    for (TrackSegment s : segments) {
      byKind.computeIfAbsent(s.kind(), k -> new ArrayList<>()).add(s);
    }
    byKind.forEach(
        (kind, list) -> {
          List<TrackSegment> sorted =
              list.stream().sorted(Comparator.comparing(TrackSegment::startedAt)).toList();
          for (int i = 0; i + 1 < sorted.size(); i++) {
            TrackSegment a = sorted.get(i);
            TrackSegment b = sorted.get(i + 1);
            if (a.endedAt() == null || a.endedAt().isAfter(b.startedAt())) {
              issues.add(
                  path + " " + kind + " segments overlap (seq " + a.seq() + ", " + b.seq() + ")");
            }
          }
        });
  }

  private void checkFatigueEvaluation(String path, FatigueEvaluation f, List<String> issues) {
    if (!f.evaluated() && f.notEvaluatedReason() == null) {
      issues.add(path + ".notEvaluatedReason is required when evaluated=false");
    }
    if (f.evaluated() && f.notEvaluatedReason() != null) {
      issues.add(path + ".notEvaluatedReason must be null when evaluated=true");
    }
    unique(path + ".sensitiveReasons", f.sensitiveReasons(), issues);
    atLeast(path + ".hrLimitBpm", f.hrLimitBpm(), 1, issues);
    if (f.decouplingPct() != null && !Double.isFinite(f.decouplingPct())) {
      issues.add(path + ".decouplingPct must be finite");
    }
    atLeast(path + ".overloadTotalMs", f.overloadTotalMs(), 0, issues);
  }

  private void checkReport(String path, Report r, List<String> issues) {
    if (r.perceivedExertion() != null && (r.perceivedExertion() < 1 || r.perceivedExertion() > 5)) {
      issues.add(path + ".perceivedExertion must be 1..5");
    }
    ratio(path + ".inRangeTimeRatio", r.inRangeTimeRatio(), issues);
    nonNegative(path + ".splitPaceVariationSecPerKm", r.splitPaceVariationSecPerKm(), issues);
    ratio(path + ".splitPaceCv", r.splitPaceCv(), issues);
    CalorieEstimate c = r.calories();
    if (c != null) {
      if (!Double.isFinite(c.weightKg()) || c.weightKg() <= 0) {
        issues.add(path + ".calories.weightKg must be > 0");
      }
      if (c.movingMs() < 0) issues.add(path + ".calories.movingMs must be >= 0");
      positive(path + ".calories.paceSecPerKm", c.paceSecPerKm(), issues);
      nonNegative(path + ".calories.caloriesKcal", c.caloriesKcal(), issues);
    }
    TargetDistanceMeasurement m = r.targetDistanceMeasurement();
    if (m != null) {
      positive(
          path + ".targetDistanceMeasurement.targetDistanceMeters",
          m.targetDistanceMeters(),
          issues);
      if (m.movingMs() < 0) issues.add(path + ".targetDistanceMeasurement.movingMs must be >= 0");
    }
    FixedTimeDistanceMeasurement f = r.fixedTimeDistanceMeasurement();
    if (f != null) {
      atLeast(
          path + ".fixedTimeDistanceMeasurement.fixedDurationMs", f.fixedDurationMs(), 1, issues);
      nonNegative(
          path + ".fixedTimeDistanceMeasurement.distanceMeters", f.distanceMeters(), issues);
    }
    Recommendation recommendation = r.recommendation();
    LevelGuidance guidance = recommendation == null ? null : recommendation.levelGuidance();
    if (guidance != null) {
      String at = path + ".recommendation.levelGuidance";
      if (recommendation.kind() != RecommendationKind.CHALLENGE) {
        issues.add(path + ".recommendation.kind must be CHALLENGE when levelGuidance is set");
      }
      Integer stage = guidance.stageNumber();
      if (stage != null && (stage < 1 || stage > MAX_JOURNEY_STAGE)) {
        issues.add(at + ".stageNumber must be 1.." + MAX_JOURNEY_STAGE);
      }
      if ((guidance.kind() == LevelGuidanceKind.CAN_CLEAR_HIGHER) != (stage != null)) {
        issues.add(at + ".stageNumber must be set only for CAN_CLEAR_HIGHER");
      }
    }
    Improvement improvement = r.improvement();
    if (improvement != null
        && improvement.numbers().values().stream().anyMatch(n -> !Double.isFinite(n))) {
      issues.add(path + ".improvement.numbers values must be finite");
    }
    ElevationProfile e = r.elevationProfile();
    if (e != null) {
      if (e.points().size() > MAX_ELEVATION_POINTS) {
        issues.add(path + ".elevationProfile.points must have at most " + MAX_ELEVATION_POINTS);
      }
      for (int i = 0; i < e.points().size(); i++) {
        ElevationPoint p = e.points().get(i);
        nonNegative(
            path + ".elevationProfile.points[" + i + "].distanceMeters",
            p.distanceMeters(),
            issues);
        if (p.elevationMeters() != null && !Double.isFinite(p.elevationMeters())) {
          issues.add(path + ".elevationProfile.points[" + i + "].elevationMeters must be finite");
        }
      }
    }
  }

  private void checkJudgement(String path, Judgement j, List<String> issues) {
    if ((j.status() == JudgementStatus.PENDING) != (j.finalizedAt() == null)) {
      issues.add(path + ".finalizedAt must be null only for PENDING");
    }
    if (j.promotionApplied() && j.status() != JudgementStatus.PASSED) {
      issues.add(path + ".promotionApplied requires PASSED");
    }
  }

  /**
   * 서버에 없던 run을 처음 저장할 때만 보는 검사. 1.6.0부터 스테이지 축 {@code RECORD}는 새로 쓰지 않으므로 422다. 이미 저장된 1.6.0 전
   * RECORD run의 같은 값 재전송은 여기까지 오지 않고 그대로 받는다(data-model 6절).
   */
  public void checkNewStart(RunStart start) {
    if (start.axis() == Axis.RECORD) {
      throw reject("LEGACY_VALUE", "1.6.0부터 스테이지 축 RECORD는 새로 쓰지 않아요.");
    }
  }

  /** 이 계정의 여정 중 run 시작 조건과 맞춰 볼 행(journeys의 id·ladder_id·kind). */
  public record LadderJourney(UUID id, UUID ladderId, JourneyKind kind) {}

  /**
   * stage run의 사다리가 이 계정 여정의 사다리면 journeyId·journeyKind가 그 여정과 같아야 한다. 여정에 속하지 않은 이전 사다리 run은 여정 없이
   * 받는다. journeyId가 이 계정의 다른 사다리 여정을 가리켜도 422다. 아직 서버에 없는 여정은 기반 상태 동기화 순서에 따라 늦게 올 수 있어 거절하지
   * 않는다(data-model 4-1·6절).
   *
   * @param journeys 이 계정의 여정 중 사다리가 start.ladderId이거나 id가 start.journeyId인 행
   */
  public void checkJourney(RunStart start, List<LadderJourney> journeys) {
    UUID ladderId = start.ladderId();
    if (start.kind() == RunKind.ASSESSMENT || ladderId == null) return;
    List<LadderJourney> onLadder =
        journeys.stream().filter(it -> it.ladderId().equals(ladderId)).toList();
    boolean matches =
        onLadder.isEmpty()
            ? journeys.stream().noneMatch(it -> it.id().equals(start.journeyId()))
            : onLadder.stream()
                .anyMatch(
                    it -> it.id().equals(start.journeyId()) && it.kind() == start.journeyKind());
    if (!matches) {
      throw reject("JOURNEY_MISMATCH", "러닝의 여정이 사다리의 여정과 맞지 않아요.");
    }
  }

  /** 시작 조건과 맞춰 보는 검사. 위반은 400이다. */
  public void checkAgainstStart(RunStart start, RunPayload payload) {
    List<String> issues = new ArrayList<>();
    switch (payload) {
      case TrackingPayload p -> {
        Tracking t = p.value();
        if (t.endedAt() != null && t.endedAt().isBefore(start.startedAt())) {
          issues.add("payload.endedAt must be >= start.startedAt");
        }
        // 가장 긴 연속 구간 거리는 버티기 여정의 거리 고정만 쓴다(data-model 5절).
        if (t.maxContinuousDistanceMeters() != null
            && (start.journeyKind() != JourneyKind.HOLD || start.axis() != Axis.DISTANCE)) {
          issues.add("payload.maxContinuousDistanceMeters is only for HOLD DISTANCE");
        }
      }
      case ReportPayload p -> {
        Report r = p.value();
        // 칼로리 근거의 체중은 시작 조건과 같아야 한다(data-model 7절).
        CalorieEstimate c = r.calories();
        if (c != null
            && (c.weightKg() != start.weightKg() || c.weightSource() != start.weightSource())) {
          issues.add("payload.calories weightKg·weightSource must equal start");
        }
        // 거리 고정(1.6.0 DISTANCE, 1.6.0 전 RECORD)의 목표 거리 실측(data-model 8절).
        TargetDistanceMeasurement m = r.targetDistanceMeasurement();
        if (m != null) {
          if (start.axis() != Axis.DISTANCE && start.axis() != Axis.RECORD) {
            issues.add("payload.targetDistanceMeasurement is only for DISTANCE");
          }
          if (start.targetDistanceMeters() == null
              || m.targetDistanceMeters() != start.targetDistanceMeters()) {
            issues.add(
                "payload.targetDistanceMeasurement.targetDistanceMeters must equal"
                    + " start.targetDistanceMeters");
          }
        }
        // 고정 시간 안 거리는 늘리기 여정만 쓰고 고정 시간은 시작 목표의 durationMs다(data-model 8-1절). passed와의 관계는 009가
        // ReportConsistencyValidator에서 본다.
        FixedTimeDistanceMeasurement f = r.fixedTimeDistanceMeasurement();
        if (f != null) {
          if (start.journeyKind() != JourneyKind.EXTEND) {
            issues.add("payload.fixedTimeDistanceMeasurement is only for EXTEND");
          }
          Goal goal = targetGoal(start);
          if (goal == null || !Objects.equals(goal.durationMs(), f.fixedDurationMs())) {
            issues.add(
                "payload.fixedTimeDistanceMeasurement.fixedDurationMs must equal the start goal"
                    + " durationMs");
          }
        }
      }
      case StartPayload p -> {}
      case JudgementPayload p -> {}
    }
    if (!issues.isEmpty()) throw fail(issues);
  }

  /**
   * tracking 전이. 종료 뒤에도 outbox가 여러 보충을 한 snapshot으로 합칠 수 있어 묶음별로 검증하고 함께 반영한다. 확정 측정값은 보호하고,
   * 심박·케이던스 추가와 심박 기반 피로 재계산만 반복해서 받는다(data-model 16절).
   */
  public TrackingChange checkTrackingChange(
      @Nullable Tracking before, Tracking after, Set<SupplementGroup> supplemented) {
    if (before == null) return TrackingChange.REPLACED;
    if (before.equals(after)) return TrackingChange.UNCHANGED;
    if ((before.completed() != null && !Objects.equals(after.completed(), before.completed()))
        || (before.goalCompletedAt() != null
            && !Objects.equals(after.goalCompletedAt(), before.goalCompletedAt()))) {
      throw conflict("COMPLETED_IMMUTABLE", "완료 여부와 목표 달성 시각은 정해진 뒤 바꿀 수 없어요.");
    }
    if (before.endedAt() == null) return TrackingChange.REPLACED;
    Set<String> changed = new HashSet<>();
    for (RecordComponent property : TRACKING_PROPERTIES) {
      if (!Objects.equals(get(property, before), get(property, after))) {
        changed.add(property.getName());
      }
    }
    Set<SupplementGroup> groups = new HashSet<>();
    Set<String> allowed = new HashSet<>();
    for (SupplementGroup candidate : SupplementGroup.values()) {
      allowed.addAll(candidate.fields());
      if (candidate.fields().stream().anyMatch(changed::contains)) {
        groups.add(candidate);
      }
    }
    if (groups.isEmpty() || !allowed.containsAll(changed)) {
      throw conflict(
          "TRACKING_FINALIZED",
          "종료된 기록은 보충 항목만 바꿀 수 있어요.",
          Map.of("fields", changed.stream().sorted().toList()));
    }
    for (SupplementGroup group : groups) {
      if (group.appendOnly()) {
        boolean cadence = group == SupplementGroup.CADENCE;
        boolean kept =
            cadence
                ? keepsAllCadence(before.cadenceSamples(), after.cadenceSamples())
                : keepsAll(before.heartRateSamples(), after.heartRateSamples());
        if (!kept) {
          throw conflict(
              "SUPPLEMENT_NOT_APPEND_ONLY",
              cadence ? "이미 저장된 케이던스는 바꾸거나 지울 수 없어요." : "이미 저장된 심박은 바꾸거나 지울 수 없어요.",
              Map.of("group", group.name()));
        }
      } else if (supplemented.contains(group)
          && !(group == SupplementGroup.FATIGUE && onlyHeartRateFatigueChanged(before, after))) {
        throw conflict(
            "SUPPLEMENT_ALREADY_APPLIED", "이미 보충한 묶음이에요.", Map.of("group", group.name()));
      }
    }
    return new TrackingChange.Supplemented(groups);
  }

  /** 008 심박 보충 후 재계산: 최초 평가의 비심박 항목과 FATIGUE·OVERLOAD 신호는 바꿀 수 없다. */
  private static boolean onlyHeartRateFatigueChanged(Tracking before, Tracking after) {
    FatigueEvaluation original = before.fatigueEvaluation();
    FatigueEvaluation recalculated = after.fatigueEvaluation();
    if (original == null
        || recalculated == null
        || after.heartRateSamples() == null
        || after.heartRateSamples().isEmpty()) return false;
    if (!original.evaluated() && !Objects.equals(before.fatigueSignals(), after.fatigueSignals())) {
      return false;
    }
    FatigueEvaluation withHeartRate =
        original
            .withHrLimitBpm(recalculated.hrLimitBpm())
            .withHrLimitSource(recalculated.hrLimitSource())
            .withDecouplingPct(recalculated.decouplingPct())
            .withDriftDetected(recalculated.driftDetected())
            .withOverloadTotalMs(recalculated.overloadTotalMs());
    return withHeartRate.equals(recalculated)
        && nonDriftSignals(before.fatigueSignals()).equals(nonDriftSignals(after.fatigueSignals()));
  }

  private static List<FatigueSignal> nonDriftSignals(@Nullable List<FatigueSignal> signals) {
    return signals == null
        ? List.of()
        : signals.stream().filter(signal -> signal.kind() != FatigueSignalKind.DRIFT).toList();
  }

  /**
   * after가 before의 심박 표본을 모두 같은 값으로 갖고 있는지. seq는 시각 순으로 다시 매길 수 있어 보지 않는다. HEALTH_CONNECT 표본은
   * after에 1초 안의 워치 값이 있으면 빠져도 된다(013 FR-020, 워치 값 우선).
   */
  private static boolean keepsAll(
      @Nullable List<HeartRateSample> before, @Nullable List<HeartRateSample> after) {
    List<HeartRateSample> merged = after == null ? List.of() : after;
    Map<List<Object>, Integer> remaining = new HashMap<>();
    List<Instant> watchTimes = new ArrayList<>();
    for (HeartRateSample sample : merged) {
      remaining.merge(identity(sample), 1, Integer::sum);
      if (sample.source() != HeartRateSource.HEALTH_CONNECT && sample.at() != null) {
        watchTimes.add(sample.at());
      }
    }
    for (HeartRateSample sample : before == null ? List.<HeartRateSample>of() : before) {
      Integer count = remaining.get(identity(sample));
      if (count != null && count > 0) {
        remaining.put(identity(sample), count - 1);
        continue;
      }
      if (!replacedByWatch(sample, watchTimes)) return false;
    }
    return true;
  }

  /** after가 before의 케이던스 표본을 모두 같은 값으로 갖고 있는지. seq는 시각 순으로 다시 매길 수 있어 보지 않는다. */
  private static boolean keepsAllCadence(
      @Nullable List<CadenceSample> before, @Nullable List<CadenceSample> after) {
    Map<List<Object>, Integer> remaining = new HashMap<>();
    for (CadenceSample sample : after == null ? List.<CadenceSample>of() : after) {
      remaining.merge(
          List.of(sample.at(), sample.spm(), sample.source(), sample.estimated()), 1, Integer::sum);
    }
    List<CadenceSample> missingEstimates = new ArrayList<>();
    for (CadenceSample sample : before == null ? List.<CadenceSample>of() : before) {
      List<Object> identity =
          List.of(sample.at(), sample.spm(), sample.source(), sample.estimated());
      Integer count = remaining.get(identity);
      if (count == null || count == 0) {
        if (!sample.estimated() || sample.source() != CadenceSource.WATCH) return false;
        missingEstimates.add(sample);
        continue;
      }
      remaining.put(identity, count - 1);
    }
    // 기존 표본을 먼저 예약한다. 대체에는 이번 요청에서 추가한 실측값만 한 번씩 쓴다.
    List<CadenceSample> newActuals = new ArrayList<>();
    for (CadenceSample sample : after == null ? List.<CadenceSample>of() : after) {
      List<Object> identity =
          List.of(sample.at(), sample.spm(), sample.source(), sample.estimated());
      int count = remaining.getOrDefault(identity, 0);
      if (count > 0 && !sample.estimated() && sample.source() == CadenceSource.WATCH) {
        newActuals.add(sample);
        remaining.put(identity, count - 1);
      }
    }
    // 시각 순으로 짝지어 가까운 후보를 공유하는 표본도 일대일 대응을 놓치지 않는다.
    missingEstimates.sort(Comparator.comparing(CadenceSample::at));
    newActuals.sort(Comparator.comparing(CadenceSample::at));
    int nextActual = 0;
    for (CadenceSample estimate : missingEstimates) {
      while (nextActual < newActuals.size()
          && Duration.between(newActuals.get(nextActual).at(), estimate.at())
                  .compareTo(Duration.ofSeconds(5))
              >= 0) {
        nextActual++;
      }
      if (nextActual == newActuals.size()
          || Duration.between(estimate.at(), newActuals.get(nextActual).at())
                  .compareTo(Duration.ofSeconds(5))
              >= 0) return false;
      nextActual++;
    }
    return true;
  }

  private static boolean replacedByWatch(HeartRateSample sample, List<Instant> watchTimes) {
    if (sample.source() != HeartRateSource.HEALTH_CONNECT || sample.at() == null) return false;
    return watchTimes.stream()
        .anyMatch(at -> Duration.between(at, sample.at()).abs().compareTo(SAME_TIME) < 0);
  }

  private static List<Object> identity(HeartRateSample sample) {
    return List.of(sample.at(), sample.bpm(), sample.trusted(), sample.source());
  }

  /** report는 비어 있던 값만 채운다. 확정된 값을 바꾸거나 null로 되돌리면 409다. */
  public void checkReportChange(@Nullable Report before, Report after) {
    if (before == null || before.equals(after)) return;
    List<String> changed = new ArrayList<>();
    fillOnly(mapper.valueToTree(before), mapper.valueToTree(after), "", changed);
    if (!changed.isEmpty()) {
      throw conflict("REPORT_FINALIZED", "이미 정해진 보고 값은 바꿀 수 없어요.", Map.of("fields", changed));
    }
  }

  private void fillOnly(JsonNode before, JsonNode after, String path, List<String> changed) {
    for (Map.Entry<String, JsonNode> field : before.properties()) {
      String name = field.getKey();
      JsonNode old = field.getValue();
      JsonNode updated = after.get(name);
      String at = path.isEmpty() ? name : path + "." + name;
      if (old.isNull()) continue;
      if (old.isObject() && updated != null && updated.isObject()) {
        fillOnly(old, updated, at, changed);
      } else if (!old.equals(updated)) {
        changed.add(at);
      }
    }
  }

  /** 판정은 004가 쓴다. 최종 판정·승급·인정은 되돌리지 않는다(data-model 6절). */
  public void checkJudgementChange(RunKind kind, @Nullable Judgement before, Judgement after) {
    if (kind == RunKind.ASSESSMENT
        && after.status() != JudgementStatus.PENDING
        && after.status() != JudgementStatus.NOT_APPLICABLE) {
      throw reject("JUDGEMENT_NOT_APPLICABLE", "측정 러닝은 판정 대상이 아니에요.");
    }
    if (after.promotionApplied() && kind != RunKind.CHALLENGE) {
      throw reject("PROMOTION_NOT_ALLOWED", "승급은 통과한 도전 러닝에만 반영해요.");
    }
    if (before == null || before.equals(after)) return;
    if (before.status() != JudgementStatus.PENDING
        && (after.status() != before.status()
            || !Objects.equals(after.finalizedAt(), before.finalizedAt()))) {
      throw conflict("JUDGEMENT_FINALIZED", "확정된 판정은 바꿀 수 없어요.");
    }
    if (before.promotionApplied() && !after.promotionApplied()) {
      throw conflict("PROMOTION_FINAL", "반영한 승급은 되돌릴 수 없어요.");
    }
    if (before.stageRunRecognized() != null
        && !Objects.equals(after.stageRunRecognized(), before.stageRunRecognized())) {
      throw conflict("RECOGNITION_FINAL", "정해진 스테이지 인정 여부는 바꿀 수 없어요.");
    }
  }

  private static ConflictException conflict(String reason, String message) {
    return conflict(reason, message, Map.of());
  }

  private static ConflictException conflict(String reason, String message, Map<String, ?> extra) {
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("reason", reason);
    details.putAll(extra);
    return new ConflictException(ErrorCodes.INVALID_TRANSITION, message, details);
  }

  private static BusinessRuleException reject(String reason, String message) {
    return new BusinessRuleException(
        ErrorCodes.INVALID_TRANSITION, message, Map.of("reason", reason));
  }

  private static ValidationException fail(List<String> issues) {
    return new ValidationException(
        "러닝 기록 값이 계약 규칙과 맞지 않아요.", Map.of("violations", List.copyOf(issues)));
  }

  // 그 run이 채우려는 목표. 도전은 도전 목표, 나머지는 시작 당시 스테이지 목표다.
  @Nullable
  private static Goal targetGoal(RunStart start) {
    if (start.kind() == RunKind.CHALLENGE && start.challengeGoal() != null) {
      return start.challengeGoal();
    }
    return start.goalSnapshot().goal();
  }

  private static Set<String> union(Set<String> a, Set<String> b) {
    Set<String> all = new HashSet<>(a);
    all.addAll(b);
    return Set.copyOf(all);
  }

  @SneakyThrows
  private static Object get(RecordComponent property, Object target) {
    return property.getAccessor().invoke(target);
  }

  private static <T> void samples(
      String path,
      List<T> list,
      ToIntFunction<T> seq,
      Function<T, Instant> at,
      List<String> issues) {
    unique(path + " seq", list.stream().map(seq::applyAsInt).toList(), issues);
    if (list.stream().anyMatch(it -> seq.applyAsInt(it) < 0)) {
      issues.add(path + " seq must be >= 0");
    }
    List<T> bySeq = list.stream().sorted(Comparator.comparingInt(seq)).toList();
    for (int i = 0; i + 1 < bySeq.size(); i++) {
      if (at.apply(bySeq.get(i + 1)).isBefore(at.apply(bySeq.get(i)))) {
        issues.add(path + " times must not go backwards in seq order");
        break;
      }
    }
  }

  private static void unique(String path, List<?> values, List<String> issues) {
    if (values.size() != new HashSet<>(values).size()) issues.add(path + " must be unique");
  }

  private static void ordered(
      String path, Instant startedAt, @Nullable Instant endedAt, List<String> issues) {
    if (endedAt != null && endedAt.isBefore(startedAt)) {
      issues.add(path + " endedAt must be >= startedAt");
    }
  }

  private static void goal(String path, Goal goal, List<String> issues) {
    goal.violations().forEach(it -> issues.add(path + ": " + it));
  }

  private static void pace(String path, PaceRange pace, List<String> issues) {
    pace.violations().forEach(it -> issues.add(path + ": " + it));
  }

  private static void positive(String path, @Nullable Double value, List<String> issues) {
    if (value != null && (!Double.isFinite(value) || value <= 0)) {
      issues.add(path + " must be > 0");
    }
  }

  private static void nonNegative(String path, @Nullable Double value, List<String> issues) {
    if (value != null && (!Double.isFinite(value) || value < 0)) {
      issues.add(path + " must be >= 0");
    }
  }

  private static void ratio(String path, @Nullable Double value, List<String> issues) {
    if (value != null && (!Double.isFinite(value) || value < 0.0 || value > 1.0)) {
      issues.add(path + " must be 0..1");
    }
  }

  private static void degrees(String path, double value, List<String> issues) {
    if (!Double.isFinite(value) || value < 0 || value >= 360) {
      issues.add(path + " must be in [0, 360)");
    }
  }

  private static void atLeast(String path, @Nullable Number value, long min, List<String> issues) {
    if (value != null && value.longValue() < min) issues.add(path + " must be >= " + min);
  }

  private static String firstLine(@Nullable String message) {
    return String.valueOf(message).lines().findFirst().orElse("");
  }

  private static String jsonPath(JsonMappingException e) {
    StringBuilder path = new StringBuilder();
    for (JsonMappingException.Reference ref : e.getPath()) {
      if (ref.getFieldName() != null) {
        path.append('.').append(ref.getFieldName());
      } else if (ref.getIndex() >= 0) {
        path.append('[').append(ref.getIndex()).append(']');
      }
    }
    return path.toString();
  }
}
