package com.learnrun.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.report.ReportConsistencyValidator;
import com.learnrun.shared.contract.ContractVersion;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorBody;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ErrorResponse;
import com.learnrun.shared.event.RunAreaApplied;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.shared.sync.LedgerResult;
import com.learnrun.shared.sync.MutationLedger;
import com.learnrun.stage.JourneyKind;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.SneakyThrows;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code POST /me/runs:sync}(openapi RunBatch·BatchResult, data-model 16절). 형식 오류는 batch 전체를 400으로
 * 거절하고, 통과하면 입력 순서대로 항목마다 트랜잭션을 따로 연다. 항목 하나는 멱등 확인 → 영역 revision 비교 → 전이 검사 → 저장 → changeSeq 발급 →
 * RunAreaApplied 발행 순서다. 항목 실패(409·404·422)는 HTTP 200 results에 CONFLICT·REJECTED로 남긴다.
 */
@Service
public class RunSyncService {
  public static final String SCOPE = "runs:sync";

  private final RunPayloadValidator validator;
  private final ReportConsistencyValidator reportConsistency;
  private final RunEntityRepository runs;
  private final JdbcTemplate jdbc;
  private final MutationLedger ledger;
  private final ChangeLogService changeLog;
  private final ApplicationEventPublisher events;
  private final List<RunStartVerifier> startVerifiers;
  private final List<RunJudgementVerifier> judgementVerifiers;
  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final TransactionTemplate transactions;

  public RunSyncService(
      RunPayloadValidator validator,
      ReportConsistencyValidator reportConsistency,
      RunEntityRepository runs,
      JdbcTemplate jdbc,
      MutationLedger ledger,
      ChangeLogService changeLog,
      ApplicationEventPublisher events,
      List<RunStartVerifier> startVerifiers,
      List<RunJudgementVerifier> judgementVerifiers,
      ObjectMapper objectMapper,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.validator = validator;
    this.reportConsistency = reportConsistency;
    this.runs = runs;
    this.jdbc = jdbc;
    this.ledger = ledger;
    this.changeLog = changeLog;
    this.events = events;
    this.startVerifiers = startVerifiers;
    this.judgementVerifiers = judgementVerifiers;
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  public BatchResult sync(UUID userId, RunBatch batch, String traceId) {
    List<ParsedMutation> parsed = validator.validate(batch);
    List<BatchItemResult> results = new ArrayList<>(parsed.size());
    for (ParsedMutation item : parsed) {
      results.add(syncItem(userId, batch.contractVersion(), item, traceId));
    }
    return new BatchResult(results);
  }

  private BatchItemResult syncItem(
      UUID userId, String contractVersion, ParsedMutation item, String traceId) {
    RunMutation m = item.mutation();
    try {
      LedgerResult<BatchItemResult> result;
      try {
        result = applyInTransaction(userId, contractVersion, item);
      } catch (DataIntegrityViolationException e) {
        // 같은 계정의 mutation은 MutationLedger가 계정 행을 잠가 차례로 처리한다.
        // 다른 계정이 같은 runId로 동시에 start하면 둘 다 행이 없다고 읽고 INSERT해 PK가 겹친다.
        // 한 번 더 처리하면 먼저 커밋된 행이 보여 다른 계정 run(404)이나 같은 값 확인으로 정리된다.
        if (!(item.payload() instanceof StartPayload)) throw e;
        result = applyInTransaction(userId, contractVersion, item);
      }
      return result.duplicate()
          ? result.response().withStatus(BatchItemStatus.DUPLICATE)
          : result.response();
    } catch (ApiException e) {
      BatchItemStatus status =
          e.getStatus() == HttpStatus.CONFLICT
              ? BatchItemStatus.CONFLICT
              : BatchItemStatus.REJECTED;
      return new BatchItemResult(
          m.mutationId(),
          m.runId(),
          status,
          null,
          null,
          null,
          new ErrorResponse(new ErrorBody(e.getCode(), e.getMessage(), traceId, e.getDetails())));
    }
  }

  private LedgerResult<BatchItemResult> applyInTransaction(
      UUID userId, String contractVersion, ParsedMutation item) {
    return Objects.requireNonNull(
        transactions.execute(
            status ->
                ledger.execute(
                    userId,
                    item.mutation().mutationId(),
                    SCOPE,
                    ledgerPayload(item.mutation()),
                    BatchItemResult.class,
                    () -> apply(userId, contractVersion, item))));
  }

  // payload 키 순서가 달라도 같은 body로 보도록 Map으로 바꿔 넘긴다(MutationLedger가 키 순서로 정렬해 해시한다).
  private Object ledgerPayload(RunMutation m) {
    return objectMapper.convertValue(m, Map.class);
  }

  private BatchItemResult apply(UUID userId, String contractVersion, ParsedMutation item) {
    RunMutation m = item.mutation();
    RunEntity existing = runs.findById(m.runId()).orElse(null);
    // 다른 계정의 run은 있다는 것도 알리지 않는다.
    if (existing != null && !existing.getUserId().equals(userId)) throw notFound();
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    RunPayload payload = item.payload();
    if (payload instanceof StartPayload start) {
      return applyStart(userId, contractVersion, m, start, existing, now);
    }
    if (existing == null) throw notFound();
    RunEntity run = existing;
    long current = run.sectionRevision(payload.section());
    if (m.baseRevision() != current) {
      throw new ConflictException(
          ErrorCodes.REVISION_CONFLICT,
          "러닝 기록이 먼저 바뀌었어요. 다시 받아서 합쳐 주세요.",
          details("section", payload.section().getWire(), "currentRevision", current));
    }
    RunStart start = read(run.getStartSnapshot(), RunStart.class);
    validator.checkAgainstStart(start, payload);
    boolean changed =
        switch (payload) {
          case TrackingPayload p -> applyTracking(run, p);
          case ReportPayload p -> applyReport(run, start, p);
          case JudgementPayload p -> applyJudgement(run, start, p);
          case StartPayload p -> throw new IllegalStateException("handled above");
        };
    if (!changed) return ack(m, run, payload.section());
    if (contractVersion.equals(ContractVersion.V1_1_0)) {
      run.setContractVersion(ContractVersion.V1_1_0);
    }
    return commit(userId, m, run, payload.section(), now);
  }

  private BatchItemResult applyStart(
      UUID userId,
      String contractVersion,
      RunMutation m,
      StartPayload payload,
      @Nullable RunEntity existing,
      Instant now) {
    if (existing != null) {
      RunStart stored = read(existing.getStartSnapshot(), RunStart.class);
      if (!payload.value().equals(stored)) {
        throw new ConflictException(
            ErrorCodes.INVALID_TRANSITION,
            "시작 조건은 처음 저장한 뒤 바꿀 수 없어요.",
            Map.of("reason", "START_IMMUTABLE"));
      }
      return ack(m, existing, RunSection.START);
    }
    if (m.baseRevision() != 0L) {
      throw new ConflictException(
          ErrorCodes.REVISION_CONFLICT,
          "아직 서버에 없는 러닝 기록이에요.",
          details("section", RunSection.START.getWire(), "currentRevision", 0));
    }
    RunStart start = payload.value();
    validator.checkNewStart(start);
    validator.checkJourney(start, journeysFor(userId, start));
    startVerifiers.forEach(it -> it.verify(userId, m.runId(), start));
    RunEntity run =
        new RunEntity(
            m.runId(),
            userId,
            contractVersion,
            start.kind().name(),
            start.mode().name(),
            start.startedAt(),
            start.zoneId(),
            start.localDate(),
            start.belongingWeek(),
            write(start),
            now);
    BatchItemResult result = commit(userId, m, run, RunSection.START, now);
    if (start.checkIn() != null) insertCheckIn(m.runId(), start.checkIn());
    return result;
  }

  private boolean applyTracking(RunEntity run, TrackingPayload payload) {
    Tracking before = run.getTracking() != null ? read(run.getTracking(), Tracking.class) : null;
    Tracking after = keepStored(payload, before);
    Set<SupplementGroup> groups = EnumSet.noneOf(SupplementGroup.class);
    for (String name : run.getSupplementedGroups()) groups.add(SupplementGroup.valueOf(name));
    switch (validator.checkTrackingChange(before, after, groups)) {
      case TrackingChange.Unchanged u -> {
        return false;
      }
      case TrackingChange.Replaced r -> {}
      case TrackingChange.Supplemented s -> {
        groups.addAll(s.groups());
        run.setSupplementedGroups(groups.stream().map(Enum::name).sorted().toArray(String[]::new));
      }
    }
    run.setTracking(write(after));
    run.setCompleted(after.completed());
    run.setEndedAt(after.endedAt());
    // 만료(RunExpiryJob) 뒤 늦게 온 종료 기록은 그대로 받고 만료 표시를 푼다.
    if (after.endedAt() != null) run.setExpiredAt(null);
    run.setTrackingRevision(run.getTrackingRevision() + 1);
    return true;
  }

  private boolean applyReport(RunEntity run, RunStart start, ReportPayload payload) {
    Report before = run.getReport() != null ? read(run.getReport(), Report.class) : null;
    Report after = keepStored(payload, before);
    if (after.equals(before)) return false;
    validator.checkReportChange(before, after);
    // 009: 비율·통과·실측 기록·목표 기록 관계. 저장된 값과 합친 뒤의 report로 본다.
    reportConsistency.check(start, after);
    run.setReport(write(after));
    run.setReportRevision(run.getReportRevision() + 1);
    return true;
  }

  private boolean applyJudgement(RunEntity run, RunStart start, JudgementPayload payload) {
    Judgement before =
        run.getJudgement() != null ? read(run.getJudgement(), Judgement.class) : null;
    Judgement after = payload.value();
    validator.checkJudgementChange(start.kind(), before, after);
    if (after.equals(before)) return false;
    judgementVerifiers.forEach(
        it ->
            it.verify(
                run.getUserId(),
                run.getId(),
                start,
                run.getTracking() == null ? null : read(run.getTracking(), Tracking.class),
                run.getReport() == null ? null : read(run.getReport(), Report.class),
                before,
                after));
    run.setJudgement(write(after));
    run.setJudgementStatus(after.status().name());
    run.setJudgementRevision(run.getJudgementRevision() + 1);
    return true;
  }

  // 1.1.0·1.6.0 선택 필드가 payload에 없으면 저장된 값을 그대로 둔다. 이전 클라이언트의 재전송이 새 값을 지우지 않게 한다.
  static Tracking keepStored(TrackingPayload payload, @Nullable Tracking before) {
    Tracking t = payload.value();
    if (before == null) return t;
    Set<String> present = payload.present();
    return t.withMaxContinuousDistanceMeters(
            present.contains("maxContinuousDistanceMeters")
                ? t.maxContinuousDistanceMeters()
                : before.maxContinuousDistanceMeters())
        .withSegments(present.contains("segments") ? t.segments() : before.segments())
        .withCompleted(present.contains("completed") ? t.completed() : before.completed())
        .withGoalCompletedAt(
            present.contains("goalCompletedAt") ? t.goalCompletedAt() : before.goalCompletedAt())
        .withCadenceValid(
            present.contains("cadenceValid") ? t.cadenceValid() : before.cadenceValid())
        .withTrackingRuleVersion(
            present.contains("trackingRuleVersion")
                ? t.trackingRuleVersion()
                : before.trackingRuleVersion())
        .withFatigueEvaluation(
            present.contains("fatigueEvaluation")
                ? t.fatigueEvaluation()
                : before.fatigueEvaluation());
  }

  static Report keepStored(ReportPayload payload, @Nullable Report before) {
    Report r = payload.value();
    if (before == null) return r;
    Set<String> present = payload.present();
    Recommendation recommendation = r.recommendation();
    if (recommendation != null
        && before.recommendation() != null
        && !present.contains(RunPayloadValidator.RECOMMENDATION_LEVEL_GUIDANCE)) {
      recommendation = recommendation.withLevelGuidance(before.recommendation().levelGuidance());
    }
    return r.withRecommendation(recommendation)
        .withFixedTimeDistanceMeasurement(
            present.contains("fixedTimeDistanceMeasurement")
                ? r.fixedTimeDistanceMeasurement()
                : before.fixedTimeDistanceMeasurement())
        .withSplitPaceCv(present.contains("splitPaceCv") ? r.splitPaceCv() : before.splitPaceCv())
        .withImprovement(present.contains("improvement") ? r.improvement() : before.improvement())
        .withGapSource(present.contains("gapSource") ? r.gapSource() : before.gapSource())
        .withElevationProfile(
            present.contains("elevationProfile")
                ? r.elevationProfile()
                : before.elevationProfile());
  }

  private BatchItemResult commit(
      UUID userId, RunMutation m, RunEntity run, RunSection section, Instant now) {
    if (section == RunSection.START) run.setStartRevision(run.getStartRevision() + 1);
    run.setRevision(run.getRevision() + 1);
    run.setUpdatedAt(now);
    // 하위 표가 FK로 runs를 참조하고 JDBC로 쓰므로 먼저 flush한다.
    runs.saveAndFlush(run);
    if (section == RunSection.REPORT && run.getReport() != null) {
      upsertReportRows(run.getId(), read(run.getReport(), Report.class));
    }
    changeLog.append(userId, ChangeEntityType.RUN, run.getId(), run.getRevision(), now);
    // 소비자는 AFTER_COMMIT으로만 받는다. 롤백되면 전달되지 않는다.
    events.publishEvent(new RunAreaApplied(this, userId, run.getId(), section, run.getRevision()));
    return ack(m, run, section);
  }

  private static BatchItemResult ack(RunMutation m, RunEntity run, RunSection section) {
    return new BatchItemResult(
        m.mutationId(),
        run.getId(),
        BatchItemStatus.APPLIED,
        run.getRevision(),
        run.sectionRevision(section),
        run.getUpdatedAt(),
        null);
  }

  // 시작 조건의 사다리나 journeyId에 해당하는 이 계정 여정(journeys는 기반 상태 동기화가 쓴다).
  private List<RunPayloadValidator.LadderJourney> journeysFor(UUID userId, RunStart start) {
    if (start.ladderId() == null) return List.of();
    return jdbc.query(
        "SELECT id, ladder_id, kind FROM journeys WHERE user_id = ? AND (ladder_id = ? OR id = CAST(? AS uuid))",
        (rs, i) ->
            new RunPayloadValidator.LadderJourney(
                rs.getObject("id", UUID.class),
                rs.getObject("ladder_id", UUID.class),
                JourneyKind.valueOf(rs.getString("kind"))),
        userId,
        start.ladderId(),
        start.journeyId());
  }

  // check_ins는 run과 1:1이고 start와 함께 한 번만 쓴다(data-model 12절).
  private void insertCheckIn(UUID runId, CheckIn c) {
    jdbc.update(
        "INSERT INTO check_ins (run_id, pain, pain_area, pain_areas, fatigue, recorded_at) VALUES"
            + " (?, ?, ?, ?, ?, ?)",
        ps -> {
          ps.setObject(1, runId);
          ps.setBoolean(2, c.pain());
          ps.setString(3, c.painArea());
          ps.setArray(
              4, ps.getConnection().createArrayOf("text", c.painAreas().toArray(new String[0])));
          ps.setInt(5, c.fatigue());
          ps.setObject(6, c.recordedAt().atOffset(ZoneOffset.UTC));
        });
  }

  // 칼로리 근거·목표 거리 실측·고정 시간 안 거리는 계산했을 때만 행이 있다(data-model 7·8·8-1절). report는 비어 있던 값만 채우므로 지우지 않는다.
  private void upsertReportRows(UUID runId, Report r) {
    CalorieEstimate c = r.calories();
    if (c != null) {
      jdbc.update(
          """
          INSERT INTO run_calorie_estimates
              (run_id, weight_kg, weight_source, moving_ms, pace_sec_per_km, met_version, calories_kcal, calculated_at)
          VALUES (?, ?, ?, ?, ?, ?, ?, ?)
          ON CONFLICT (run_id) DO UPDATE SET
              weight_kg = EXCLUDED.weight_kg, weight_source = EXCLUDED.weight_source, moving_ms = EXCLUDED.moving_ms,
              pace_sec_per_km = EXCLUDED.pace_sec_per_km, met_version = EXCLUDED.met_version,
              calories_kcal = EXCLUDED.calories_kcal, calculated_at = EXCLUDED.calculated_at
          """,
          runId,
          new BigDecimal(Double.toString(c.weightKg())),
          c.weightSource().name(),
          c.movingMs(),
          c.paceSecPerKm(),
          c.metVersion(),
          c.caloriesKcal(),
          c.calculatedAt().atOffset(ZoneOffset.UTC));
    }
    TargetDistanceMeasurement t = r.targetDistanceMeasurement();
    if (t != null) {
      jdbc.update(
          """
          INSERT INTO run_target_distance_measurements
              (run_id, target_distance_meters, moving_ms, reached_at, calculated_at, rule_version)
          VALUES (?, ?, ?, ?, ?, ?)
          ON CONFLICT (run_id) DO UPDATE SET
              target_distance_meters = EXCLUDED.target_distance_meters, moving_ms = EXCLUDED.moving_ms,
              reached_at = EXCLUDED.reached_at, calculated_at = EXCLUDED.calculated_at, rule_version = EXCLUDED.rule_version
          """,
          runId,
          t.targetDistanceMeters(),
          t.movingMs(),
          t.reachedAt().atOffset(ZoneOffset.UTC),
          t.calculatedAt().atOffset(ZoneOffset.UTC),
          t.ruleVersion());
    }
    FixedTimeDistanceMeasurement f = r.fixedTimeDistanceMeasurement();
    if (f != null) {
      jdbc.update(
          """
          INSERT INTO run_fixed_time_distance_measurements
              (run_id, fixed_duration_ms, distance_meters, reached_at, calculated_at, rule_version)
          VALUES (?, ?, ?, ?, ?, ?)
          ON CONFLICT (run_id) DO UPDATE SET
              fixed_duration_ms = EXCLUDED.fixed_duration_ms, distance_meters = EXCLUDED.distance_meters,
              reached_at = EXCLUDED.reached_at, calculated_at = EXCLUDED.calculated_at, rule_version = EXCLUDED.rule_version
          """,
          runId,
          f.fixedDurationMs(),
          f.distanceMeters(),
          f.reachedAt().atOffset(ZoneOffset.UTC),
          f.calculatedAt().atOffset(ZoneOffset.UTC),
          f.ruleVersion());
    }
  }

  @SneakyThrows
  private String write(Object value) {
    return objectMapper.writeValueAsString(value);
  }

  @SneakyThrows
  private <T> T read(String json, Class<T> type) {
    return objectMapper.readValue(json, type);
  }

  // 키 순서를 지키는 오류 details.
  private static Map<String, Object> details(String k1, Object v1, String k2, Object v2) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put(k1, v1);
    map.put(k2, v2);
    return map;
  }

  private static ApiException notFound() {
    return new ApiException(
        HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "러닝 기록을 찾을 수 없어요.", Map.of());
  }
}
