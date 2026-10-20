package com.learnrun.shared.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

/**
 * sync_mutations 멱등 처리(data-model 16절).
 *
 * <ul>
 *   <li>(userId, mutationId)가 처음이면 {@code apply}를 실행하고 응답(ack)을 같은 트랜잭션에 저장한다.
 *   <li>같은 mutationId·같은 body면 저장한 응답을 그대로 돌려준다.
 *   <li>같은 mutationId인데 body나 endpoint(scope)가 다르면 409 MUTATION_CONFLICT.
 * </ul>
 *
 * {@code apply}가 예외로 끝나면 트랜잭션과 함께 기록도 남지 않는다.
 */
@Service
public class MutationLedger {
  private final JdbcTemplate jdbc;
  private final ChangeLogService changeLog;
  private final Clock clock;
  private final ObjectMapper mapper;

  public MutationLedger(
      JdbcTemplate jdbc, ObjectMapper objectMapper, ChangeLogService changeLog, Clock clock) {
    this.jdbc = jdbc;
    this.changeLog = changeLog;
    this.clock = clock;
    this.mapper =
        objectMapper.copy().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
  }

  public <T> LedgerResult<T> execute(
      UUID userId,
      UUID mutationId,
      String scope,
      Object payload,
      Class<T> responseType,
      Supplier<T> apply) {
    Transactions.requireTransaction();
    changeLog.lockAccount(userId);
    String hash = payloadHash(payload);
    StoredMutation stored = find(userId, mutationId);
    if (stored != null) {
      if (!stored.scope().equals(scope) || !stored.payloadHash().equals(hash)) {
        throw new ConflictException(
            ErrorCodes.MUTATION_CONFLICT,
            "같은 mutationId로 다른 요청이 이미 처리됐어요.",
            Map.of("mutationId", mutationId.toString()));
      }
      return new LedgerResult<>(read(stored.responseBody(), responseType), true);
    }
    T response = apply.get();
    jdbc.update(
        """
        INSERT INTO sync_mutations (user_id, mutation_id, scope, payload_hash, response_status, response_body, created_at)
        VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)""",
        userId,
        mutationId,
        scope,
        hash,
        200,
        write(response),
        clock.instant().atOffset(ZoneOffset.UTC));
    return new LedgerResult<>(response, false);
  }

  @SneakyThrows
  public String payloadHash(Object payload) {
    byte[] digest = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(payload));
    return HexFormat.of().formatHex(digest);
  }

  @Nullable
  private StoredMutation find(UUID userId, UUID mutationId) {
    List<StoredMutation> rows =
        jdbc.query(
            "SELECT scope, payload_hash, response_body FROM sync_mutations WHERE user_id = ? AND mutation_id = ?",
            (rs, rowNum) ->
                new StoredMutation(
                    rs.getString("scope"),
                    rs.getString("payload_hash"),
                    rs.getString("response_body")),
            userId,
            mutationId);
    return rows.isEmpty() ? null : rows.get(0);
  }

  // Jackson 예외는 그대로 던진다.
  @SneakyThrows
  private <T> T read(String json, Class<T> type) {
    return mapper.readValue(json, type);
  }

  @SneakyThrows
  private String write(Object value) {
    return mapper.writeValueAsString(value);
  }

  private record StoredMutation(String scope, String payloadHash, String responseBody) {}
}
