package com.learnrun.weight;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.BatchResult;
import com.learnrun.shared.error.*;
import com.learnrun.shared.sync.LedgerResult;
import com.learnrun.shared.sync.MutationLedger;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.SneakyThrows;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class WeightService {
  private static final Set<String> FIELDS =
      Set.of(
          "id",
          "measuredAt",
          "zoneId",
          "localDate",
          "weightKg",
          "source",
          "entryPoint",
          "externalRecordId");
  // 직접 입력 진입 지점. PROFILE은 019 FR-018(V52, 011 계약 1.1.0)에서 더했다.
  private static final Set<String> MANUAL_ENTRY_POINTS =
      Set.of("RECORDS", "ONBOARDING", "GOAL_CHANGE", "PROFILE");
  private final JdbcTemplate jdbc;
  private final MutationLedger ledger;
  private final ObjectMapper mapper;
  private final Clock clock;
  private final TransactionTemplate transactions;

  public WeightService(
      JdbcTemplate jdbc,
      MutationLedger ledger,
      ObjectMapper mapper,
      Clock clock,
      PlatformTransactionManager manager) {
    this.jdbc = jdbc;
    this.ledger = ledger;
    this.mapper = mapper.copy().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    this.clock = clock;
    this.transactions = new TransactionTemplate(manager);
  }

  public BatchResult sync(UUID userId, String body, String traceId) {
    JsonNode batch;
    try {
      batch =
          mapper
              .reader()
              .with(
                  DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS,
                  DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
              .readTree(body);
    } catch (JsonProcessingException e) {
      throw malformed();
    }
    fields(batch, Set.of("contractVersion", "items"));
    if (!batch.path("contractVersion").asText().equals("1.0.0")
        || !batch.path("items").isArray()
        || batch.path("items").isEmpty()
        || batch.path("items").size() > 100) throw malformed();
    // 구조 오류는 아무 항목도 쓰기 전에 확인한다. 값의 유효성은 항목 트랜잭션에서 검사한다.
    List<Mutation> items = new ArrayList<>();
    for (JsonNode item : batch.path("items")) {
      fields(item, Set.of("mutationId", "record"));
      JsonNode record = item.path("record");
      fields(record, FIELDS);
      UUID mutationId = uuid(item.path("mutationId"));
      UUID id = uuid(record.path("id"));
      for (String name : FIELDS) {
        if (name.equals("weightKg")) {
          if (!record.path(name).isNumber()) throw malformed();
        } else if (!name.equals("externalRecordId") && !record.path(name).isTextual()) {
          throw malformed();
        }
      }
      if (!record.path("externalRecordId").isNull() && !record.path("externalRecordId").isTextual())
        throw malformed();
      items.add(new Mutation(mutationId, id, record));
    }
    List<BatchItemResult> results = new ArrayList<>();
    for (Mutation item : items) {
      try {
        LedgerResult<BatchItemResult> result;
        try {
          result = transact(userId, item);
        } catch (DataIntegrityViolationException e) {
          // 서로 다른 계정이 같은 UUID를 동시에 생성하면 새 트랜잭션에서 소유권을 다시 확인한다.
          result = transact(userId, item);
        }
        results.add(
            result.duplicate()
                ? result.response().withStatus(BatchItemStatus.DUPLICATE)
                : result.response());
      } catch (ApiException e) {
        results.add(
            new BatchItemResult(
                item.mutationId(),
                item.id(),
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

  private LedgerResult<BatchItemResult> transact(UUID userId, Mutation item) {
    return Objects.requireNonNull(
        transactions.execute(
            status ->
                ledger.execute(
                    userId,
                    item.mutationId(),
                    "weights:sync",
                    mapper.convertValue(item.record(), Map.class),
                    BatchItemResult.class,
                    () -> apply(userId, item))));
  }

  private BatchItemResult apply(UUID userId, Mutation item) {
    Input input = parse(item.record());
    List<WeightRecord> sameId =
        jdbc.query("SELECT * FROM weight_records WHERE id = ?", WeightService::row, item.id());
    if (!sameId.isEmpty()) {
      WeightRecord stored = sameId.getFirst();
      if (!stored.userId().equals(userId))
        throw new ApiException(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "체중 기록을 찾을 수 없어요.");
      if (!input.equals(inputOf(stored)))
        throw new ConflictException(
            ErrorCodes.INVALID_TRANSITION,
            "체중 원본은 바꿀 수 없어요.",
            Map.of("reason", "WEIGHT_IMMUTABLE"));
      return ack(item, stored, BatchItemStatus.DUPLICATE);
    }
    if (input.source().equals("HEALTH_CONNECT")) {
      List<WeightRecord> existing =
          jdbc.query(
              "SELECT * FROM weight_records WHERE user_id = ? AND source = 'HEALTH_CONNECT' AND"
                  + " external_record_id = ?",
              WeightService::row,
              userId,
              input.externalRecordId());
      if (!existing.isEmpty()) return ack(item, existing.getFirst(), BatchItemStatus.DUPLICATE);
    }
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    long seq =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM weight_records WHERE user_id = ?",
                Long.class,
                userId));
    jdbc.update(
        """
        INSERT INTO weight_records (id, user_id, measured_at, zone_id, local_date, weight_kg,
            source, entry_point, external_record_id, created_at, revision, updated_at, change_seq, measured_at_exact)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?)
        """,
        item.id(),
        userId,
        input.measuredAt().atOffset(ZoneOffset.UTC),
        input.zoneId(),
        input.localDate(),
        input.weightKg(),
        input.source(),
        input.entryPoint(),
        input.externalRecordId(),
        now.atOffset(ZoneOffset.UTC),
        now.atOffset(ZoneOffset.UTC),
        seq,
        input.measuredAt().toString());
    return new BatchItemResult(
        item.mutationId(), item.id(), BatchItemStatus.APPLIED, 1L, null, now, null);
  }

  private Input parse(JsonNode n) {
    try {
      Instant measured = Instant.parse(n.path("measuredAt").textValue());
      String zone = n.path("zoneId").textValue();
      LocalDate date = LocalDate.parse(n.path("localDate").textValue());
      BigDecimal weight = n.path("weightKg").decimalValue().stripTrailingZeros();
      String source = n.path("source").textValue();
      String entry = n.path("entryPoint").textValue();
      String external =
          n.path("externalRecordId").isNull() ? null : n.path("externalRecordId").textValue();
      if (!date.equals(measured.atZone(ZoneId.of(zone)).toLocalDate())
          || measured.isAfter(clock.instant().plusSeconds(300))
          || weight.compareTo(BigDecimal.valueOf(30)) < 0
          || weight.compareTo(BigDecimal.valueOf(200)) > 0
          || !(source.equals("MANUAL")
                  && MANUAL_ENTRY_POINTS.contains(entry)
                  && external == null
                  && weight.scale() <= 1
              || source.equals("HEALTH_CONNECT")
                  && entry.equals("HEALTH_CONNECT")
                  && external != null
                  && !external.isEmpty()
                  && external.length() <= 256)) throw invalid();
      return new Input(measured, zone, date, weight, source, entry, external);
    } catch (DateTimeException e) {
      throw invalid();
    }
  }

  @Transactional(readOnly = true)
  public WeightPage page(UUID userId, @Nullable String cursor, int limit) {
    if (limit < 1 || limit > 100)
      throw new ValidationException("limit은 1부터 100까지예요.", Map.of("parameter", "limit"));
    Position position = cursor == null ? new Position(0, null) : decode(userId, cursor);
    long upper =
        position.upper() == null
            ? Objects.requireNonNull(
                jdbc.queryForObject(
                    "SELECT COALESCE(MAX(change_seq), 0) FROM weight_records WHERE user_id = ?",
                    Long.class,
                    userId))
            : position.upper();
    List<Sequenced> rows =
        jdbc.query(
            "SELECT * FROM weight_records WHERE user_id = ? AND change_seq > ? AND change_seq <= ?"
                + " ORDER BY change_seq LIMIT ?",
            (rs, i) -> new Sequenced(row(rs, i), rs.getLong("change_seq")),
            userId,
            position.after(),
            upper,
            limit + 1);
    boolean more = rows.size() > limit;
    List<Sequenced> selected = rows.subList(0, Math.min(limit, rows.size()));
    Position next =
        more ? new Position(selected.getLast().seq(), upper) : new Position(upper, null);
    return new WeightPage(
        selected.stream().map(Sequenced::record).toList(), encode(userId, next), more);
  }

  private static WeightRecord row(ResultSet rs, int index) throws SQLException {
    return new WeightRecord(
        rs.getObject("id", UUID.class),
        Instant.parse(rs.getString("measured_at_exact")),
        rs.getString("zone_id"),
        rs.getObject("local_date", LocalDate.class),
        rs.getBigDecimal("weight_kg"),
        rs.getString("source"),
        rs.getString("entry_point"),
        rs.getString("external_record_id"),
        rs.getObject("user_id", UUID.class),
        rs.getObject("created_at", OffsetDateTime.class).toInstant(),
        rs.getLong("revision"),
        rs.getObject("updated_at", OffsetDateTime.class).toInstant());
  }

  private static Input inputOf(WeightRecord r) {
    return new Input(
        r.measuredAt(),
        r.zoneId(),
        r.localDate(),
        r.weightKg().stripTrailingZeros(),
        r.source(),
        r.entryPoint(),
        r.externalRecordId());
  }

  private static BatchItemResult ack(Mutation m, WeightRecord r, BatchItemStatus status) {
    return new BatchItemResult(
        m.mutationId(), r.id(), status, r.revision(), null, r.updatedAt(), null);
  }

  private static void fields(JsonNode n, Set<String> expected) {
    if (n == null) throw malformed();
    Set<String> actual = new HashSet<>();
    n.fieldNames().forEachRemaining(actual::add);
    if (!n.isObject() || !actual.equals(expected)) throw malformed();
  }

  private static UUID uuid(JsonNode n) {
    try {
      if (!n.isTextual()
          || !n.textValue().matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
        throw malformed();
      return UUID.fromString(n.textValue());
    } catch (IllegalArgumentException e) {
      throw malformed();
    }
  }

  private static ValidationException malformed() {
    return new ValidationException("체중 동기화 요청 형식이 맞지 않아요.");
  }

  private static ApiException invalid() {
    return new ApiException(
        HttpStatus.UNPROCESSABLE_ENTITY,
        ErrorCodes.VALIDATION_FAILED,
        "체중 기록 값을 확인해 주세요.",
        Map.of("status", 422));
  }

  private static String encode(UUID userId, Position p) {
    String raw = "w1." + tag(userId) + "." + p.after() + "." + (p.upper() == null ? "" : p.upper());
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  private static Position decode(UUID userId, String cursor) {
    try {
      String[] parts =
          new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8)
              .split("\\.", -1);
      if (parts.length != 4 || !parts[0].equals("w1") || !parts[1].equals(tag(userId)))
        throw new IllegalArgumentException();
      long after = Long.parseLong(parts[2]);
      Long upper = parts[3].isEmpty() ? null : Long.valueOf(parts[3]);
      if (after < 0 || upper != null && upper < after) throw new IllegalArgumentException();
      return new Position(after, upper);
    } catch (IllegalArgumentException e) {
      throw new ValidationException("cursor 형식이 맞지 않아요.", Map.of("parameter", "cursor"));
    }
  }

  @SneakyThrows
  private static String tag(UUID userId) {
    return HexFormat.of()
        .formatHex(
            MessageDigest.getInstance("SHA-256")
                .digest(("weights-cursor:" + userId).getBytes(StandardCharsets.UTF_8)),
            0,
            8);
  }

  private record Mutation(UUID mutationId, UUID id, JsonNode record) {}

  private record Input(
      Instant measuredAt,
      String zoneId,
      LocalDate localDate,
      BigDecimal weightKg,
      String source,
      String entryPoint,
      @Nullable String externalRecordId) {}

  private record Position(long after, @Nullable Long upper) {}

  private record Sequenced(WeightRecord record, long seq) {}

  public record WeightPage(List<WeightRecord> items, String nextCursor, boolean hasMore) {}
}
