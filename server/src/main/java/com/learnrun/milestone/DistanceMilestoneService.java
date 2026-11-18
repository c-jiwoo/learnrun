package com.learnrun.milestone;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.milestone.MilestoneModels.Action;
import com.learnrun.milestone.MilestoneModels.Batch;
import com.learnrun.milestone.MilestoneModels.Create;
import com.learnrun.milestone.MilestoneModels.Mutation;
import com.learnrun.milestone.MilestoneModels.Page;
import com.learnrun.milestone.MilestoneModels.View;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.BatchResult;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorBody;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ErrorResponse;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.sync.MutationLedger;
import com.learnrun.shared.time.ContractInstants;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.SneakyThrows;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class DistanceMilestoneService {
  private static final String SCOPE = "distance-milestones:sync";
  // 앱 거리 이정표 카탈로그와 같은 버전·대상이다.
  // 업데이트 전에 쌓인 outbox도 생성 당시 카탈로그로 검증한다.
  public static final String VERSION = "2026-11-11";
  private static final Map<String, Double> TARGETS =
      Map.ofEntries(
          Map.entry("EIFFEL_TOWER", 330.0),
          Map.entry("HALLASAN", 1950.0),
          Map.entry("EVEREST", 8850.0),
          Map.entry("MARIANA_TRENCH", 10994.0),
          Map.entry("PANAMA_CANAL", 82000.0),
          Map.entry("LONGEST_BRIDGE", 164800.0),
          Map.entry("JEJU_OLLE", 437000.0),
          Map.entry("CAMINO_DE_SANTIAGO", 800000.0),
          Map.entry("SAHARA_CROSSING", 1800000.0),
          Map.entry("USA_CROSSING", 3940000.0),
          Map.entry("KOREA_COASTLINE", 4544000.0),
          Map.entry("EARTH_CORE", 6371000.0),
          Map.entry("GREAT_WALL", 8852000.0),
          Map.entry("TRANS_SIBERIAN", 9289000.0),
          Map.entry("POLE_TO_POLE", 20004000.0),
          Map.entry("GEO_SATELLITE", 35786000.0),
          Map.entry("EARTH_LAP", 40075000.0),
          Map.entry("MOON", 384400000.0));

  private static final Map<String, Double> LEGACY_TARGETS =
      Map.of(
          "EIFFEL_TOWER", 330.0,
          "LOTTE_WORLD_TOWER", 560.0,
          "HALLASAN", 1950.0,
          "EVEREST", 8850.0,
          "HALF_MARATHON", 21100.0,
          "FULL_MARATHON", 42195.0,
          "SEOUL_DULLE_GIL", 157000.0,
          "SEOUL_DAEJEON", 140000.0,
          "SEOUL_BUSAN", 400000.0,
          "HAN_RIVER", 494000.0);

  /** 누적 거리가 before에서 after로 늘 때 새로 넘은 현재 카탈로그 대상. 앱 MilestoneDetector와 같은 조건이고 가까운 대상부터 준다. */
  public static List<String> reachedTargets(double before, double after) {
    return TARGETS.entrySet().stream()
        .filter(e -> before < e.getValue() && e.getValue() <= after)
        .sorted(Map.Entry.comparingByValue())
        .map(Map.Entry::getKey)
        .toList();
  }

  private final JdbcTemplate jdbc;
  private final MutationLedger ledger;
  private final ObjectMapper mapper;
  private final Clock clock;
  private final TransactionTemplate transactions;

  public DistanceMilestoneService(
      JdbcTemplate jdbc,
      MutationLedger ledger,
      ObjectMapper mapper,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.jdbc = jdbc;
    this.ledger = ledger;
    this.mapper = mapper;
    this.clock = clock;
    transactions = new TransactionTemplate(transactionManager);
  }

  public BatchResult sync(UUID userId, Batch batch, String traceId) {
    validateBatch(batch);
    List<BatchItemResult> results = new ArrayList<>();
    for (Mutation m : batch.items()) {
      try {
        var result =
            Objects.requireNonNull(
                transactions.execute(
                    status ->
                        ledger.execute(
                            userId,
                            m.mutationId(),
                            SCOPE,
                            mapper.convertValue(m, Map.class),
                            BatchItemResult.class,
                            () -> apply(userId, m))));
        results.add(
            result.duplicate()
                ? result.response().withStatus(BatchItemStatus.DUPLICATE)
                : result.response());
      } catch (ApiException e) {
        // MARK는 id 없이 대상을 지정하므로, 대상이 없으면 요청의 mutationId를 돌려준다.
        UUID entityId = m.create() == null ? m.mutationId() : m.create().id();
        results.add(
            new BatchItemResult(
                m.mutationId(),
                entityId,
                e.getStatus() == HttpStatus.CONFLICT
                    ? BatchItemStatus.CONFLICT
                    : BatchItemStatus.REJECTED,
                null,
                null,
                null,
                new ErrorResponse(
                    new ErrorBody(e.getCode(), e.getMessage(), traceId, e.getDetails()))));
      }
    }
    return new BatchResult(results);
  }

  private static void validateBatch(Batch batch) {
    if (!"1.0.0".equals(batch.contractVersion())
        || batch.items().isEmpty()
        || batch.items().size() > 100) {
      throw new ValidationException("contractVersion은 1.0.0, 항목 수는 1~100개여야 해요.");
    }
    for (Mutation m : batch.items()) {
      if (m == null
          || (m.action() == Action.CREATE && m.create() == null)
          || (m.action() == Action.MARK_CELEBRATED
              && (m.targetKey() == null || m.celebratedAt() == null))) {
        throw new ValidationException("action에 필요한 값이 없어요.");
      }
    }
  }

  private BatchItemResult apply(UUID userId, Mutation m) {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    if (m.action() == Action.CREATE) {
      Create c = m.create();
      Map<String, Double> catalog =
          VERSION.equals(c.catalogVersion())
              ? TARGETS
              : "draft-2026-10-19".equals(c.catalogVersion()) ? LEGACY_TARGETS : Map.of();
      Double target = catalog.get(c.targetKey());
      if (target == null
          || !Double.isFinite(c.cumulativeBeforeMeters())
          || !Double.isFinite(c.cumulativeAfterMeters())
          || c.cumulativeBeforeMeters() < 0
          || c.cumulativeBeforeMeters() >= target
          || c.cumulativeAfterMeters() < target) {
        throw new BusinessRuleException("INVALID_MILESTONE", "비교 대상과 처음 넘어선 거리를 확인해 주세요.");
      }
      if (jdbc.queryForList(
              "SELECT id FROM runs WHERE id=? AND user_id=? FOR KEY SHARE",
              UUID.class,
              c.runId(),
              userId)
          .isEmpty()) {
        throw new BusinessRuleException("RUN_NOT_SYNCED", "먼저 러닝 기록을 올려 주세요.");
      }
      // ledger가 커밋까지 계정을 잠근다. unique 충돌도 DB에서 처리해 먼저 저장된 대상을 유지한다.
      View existing = find(userId, c.targetKey());
      if (existing != null) return ack(m, existing, BatchItemStatus.DUPLICATE);
      long seq = nextSeq(userId);
      int inserted =
          jdbc.update(
              """
              INSERT INTO distance_milestones
              (id,user_id,target_key,catalog_version,run_id,cumulative_before_meters,cumulative_after_meters,
               reached_at,revision,updated_at,change_seq)
              VALUES (?,?,?,?,?,?,?,?,1,?,?) ON CONFLICT DO NOTHING
              """,
              c.id(),
              userId,
              c.targetKey(),
              c.catalogVersion(),
              c.runId(),
              c.cumulativeBeforeMeters(),
              c.cumulativeAfterMeters(),
              utc(c.reachedAt()),
              utc(now),
              seq);
      if (inserted == 0) {
        existing = find(userId, c.targetKey());
        if (existing != null) return ack(m, existing, BatchItemStatus.DUPLICATE);
        throw new ConflictException(ErrorCodes.INVALID_TRANSITION, "이정표 식별자가 이미 사용됐어요.", Map.of());
      }
      View created = Objects.requireNonNull(find(userId, c.targetKey()));
      append(userId, seq, created);
      return ack(m, created, BatchItemStatus.APPLIED);
    }
    View existing = find(userId, m.targetKey());
    if (existing == null)
      throw new ApiException(
          HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "이정표를 찾을 수 없어요.", Map.of());
    if (existing.celebratedAt() != null) return ack(m, existing, BatchItemStatus.DUPLICATE);
    long seq = nextSeq(userId);
    jdbc.update(
        """
        UPDATE distance_milestones SET celebrated_at=?, revision=revision+1, updated_at=?, change_seq=?
        WHERE id=? AND user_id=? AND celebrated_at IS NULL
        """,
        utc(m.celebratedAt()),
        utc(now),
        seq,
        existing.id(),
        userId);
    View changed = Objects.requireNonNull(find(userId, m.targetKey()));
    append(userId, seq, changed);
    return ack(m, changed, BatchItemStatus.APPLIED);
  }

  private static BatchItemResult ack(Mutation mutation, View row, BatchItemStatus status) {
    return new BatchItemResult(
        mutation.mutationId(), row.id(), status, row.revision(), null, row.updatedAt(), null);
  }

  @Nullable
  private View find(UUID userId, String target) {
    List<View> rows =
        jdbc.query(
            "SELECT * FROM distance_milestones WHERE user_id=? AND target_key=?",
            (rs, n) -> view(rs),
            userId,
            target);
    return rows.isEmpty() ? null : rows.get(0);
  }

  private static View view(ResultSet rs) throws SQLException {
    return new View(
        rs.getObject("id", UUID.class),
        rs.getString("target_key"),
        rs.getString("catalog_version"),
        rs.getObject("run_id", UUID.class),
        rs.getDouble("cumulative_before_meters"),
        rs.getDouble("cumulative_after_meters"),
        ContractInstants.read(rs, "reached_at"),
        ContractInstants.read(rs, "celebrated_at"),
        rs.getLong("revision"),
        ContractInstants.read(rs, "updated_at"));
  }

  @SneakyThrows
  private void append(UUID userId, long seq, View row) {
    jdbc.update(
        "INSERT INTO distance_milestone_changes(user_id,change_seq,milestone_id,snapshot) VALUES"
            + " (?,?,?,CAST(? AS jsonb))",
        userId,
        seq,
        row.id(),
        mapper.writeValueAsString(row));
  }

  private long latestSeq(UUID userId) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT COALESCE((SELECT last_change_seq FROM distance_milestone_streams WHERE"
                + " user_id=?),0)",
            Long.class,
            userId));
  }

  private long nextSeq(UUID userId) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            """
            INSERT INTO distance_milestone_streams(user_id,last_change_seq) VALUES (?,1)
            ON CONFLICT (user_id) DO UPDATE SET last_change_seq=distance_milestone_streams.last_change_seq+1
            RETURNING last_change_seq
            """,
            Long.class,
            userId));
  }

  @Transactional(readOnly = true)
  public Page page(UUID userId, @Nullable String cursor, int limit) {
    if (limit < 1 || limit > 100)
      throw new ValidationException("limit은 1~100이어야 해요.", Map.of("parameter", "limit"));
    MilestoneCursor position = MilestoneCursor.decode(userId, cursor);
    long upper = position.upper() == null ? latestSeq(userId) : position.upper();
    List<Change> rows =
        jdbc.query(
            """
            SELECT snapshot, change_seq FROM (
              SELECT DISTINCT ON (milestone_id) milestone_id, snapshot, change_seq
              FROM distance_milestone_changes WHERE user_id=? AND change_seq>? AND change_seq<=?
              ORDER BY milestone_id, change_seq DESC
            ) changes ORDER BY change_seq LIMIT ?
            """,
            (rs, n) -> new Change(rs.getLong("change_seq"), readView(rs.getString("snapshot"))),
            userId,
            position.after(),
            upper,
            limit + 1);
    boolean more = rows.size() > limit;
    List<Change> page = rows.subList(0, Math.min(limit, rows.size()));
    MilestoneCursor next =
        more
            ? new MilestoneCursor(page.get(page.size() - 1).seq(), upper)
            : new MilestoneCursor(upper, null);
    return new Page(page.stream().map(Change::view).toList(), next.encode(userId), more);
  }

  @SneakyThrows
  private View readView(String json) {
    return mapper.readValue(json, View.class);
  }

  private record Change(long seq, View view) {}

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }
}
