package com.learnrun.shared.sync;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

/**
 * 계정별 changeSeq 발급(data-model 16절). users 행을 FOR UPDATE로 잠근 채 다음 번호를 쓰므로 같은 계정의 변경은 커밋 순서대로 번호가 붙고,
 * 커밋되지 않은 번호를 건너뛴 cursor가 생기지 않는다. 호출자의 트랜잭션 안에서만 쓴다.
 */
@Service
@RequiredArgsConstructor
public class ChangeLogService {
  private final JdbcTemplate jdbc;

  /** 계정 단위 직렬화 지점. 트랜잭션이 끝날 때까지 같은 계정의 다른 변경은 기다린다. */
  public void lockAccount(UUID userId) {
    Transactions.requireTransaction();
    List<UUID> found =
        jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", UUID.class, userId);
    if (found.isEmpty()) {
      throw new IllegalStateException("account not found");
    }
  }

  public long append(
      UUID userId, ChangeEntityType entityType, UUID entityId, long revision, Instant at) {
    lockAccount(userId);
    long next =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM change_log WHERE user_id = ?",
                Long.class,
                userId));
    jdbc.update(
        """
        INSERT INTO change_log (user_id, change_seq, entity_type, entity_id, revision, created_at)
        VALUES (?, ?, ?, ?, ?, ?)""",
        userId,
        next,
        entityType.name(),
        entityId,
        revision,
        at.atOffset(ZoneOffset.UTC));
    return next;
  }

  /** 엔티티의 마지막 변경. 없으면 null. */
  @Nullable
  public ChangeEntry latest(UUID userId, ChangeEntityType entityType, UUID entityId) {
    List<ChangeEntry> rows =
        jdbc.query(
            """
            SELECT change_seq, entity_type, entity_id, revision, created_at
            FROM change_log
            WHERE user_id = ? AND entity_type = ? AND entity_id = ?
            ORDER BY revision DESC, change_seq DESC
            LIMIT 1""",
            (rs, rowNum) -> entry(rs),
            userId,
            entityType.name(),
            entityId);
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** cursor 다음 변경을 changeSeq 순서로. */
  public List<ChangeEntry> after(UUID userId, long afterSeq, int limit) {
    return jdbc.query(
        """
        SELECT change_seq, entity_type, entity_id, revision, created_at
        FROM change_log
        WHERE user_id = ? AND change_seq > ?
        ORDER BY change_seq
        LIMIT ?""",
        (rs, rowNum) -> entry(rs),
        userId,
        afterSeq,
        limit);
  }

  private static ChangeEntry entry(ResultSet rs) throws SQLException {
    return new ChangeEntry(
        rs.getLong("change_seq"),
        ChangeEntityType.valueOf(rs.getString("entity_type")),
        rs.getObject("entity_id", UUID.class),
        rs.getLong("revision"),
        rs.getObject("created_at", OffsetDateTime.class).toInstant());
  }
}
