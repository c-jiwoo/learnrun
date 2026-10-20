package com.learnrun.consent;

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
import org.springframework.jdbc.core.RowMapper;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

/** `consent_records`(V1). 행은 지우지 않고 철회 시각만 한 번 채운다. */
@Repository
@RequiredArgsConstructor
public class ConsentRecordRepository {
  private static final String COLUMNS =
      "id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at,"
          + " server_received_at";

  private static final RowMapper<StoredConsent> MAPPER =
      (rs, rowNum) ->
          new StoredConsent(
              rs.getObject("user_id", UUID.class),
              new ConsentRecord(
                  rs.getObject("id", UUID.class),
                  ConsentKind.valueOf(rs.getString("kind")),
                  rs.getString("text_version"),
                  Objects.requireNonNull(instant(rs, "agreed_at")),
                  instant(rs, "withdrawn_at"),
                  instant(rs, "withdrawal_observed_at"),
                  Objects.requireNonNull(instant(rs, "server_received_at"))));

  private final JdbcTemplate jdbc;

  public List<ConsentRecord> findAll(UUID userId) {
    return jdbc
        .query(
            "SELECT " + COLUMNS + " FROM consent_records WHERE user_id = ? ORDER BY agreed_at, id",
            MAPPER,
            userId)
        .stream()
        .map(StoredConsent::record)
        .toList();
  }

  /** 계정과 상관없이 id로 찾는다. 소유 확인은 호출자가 한다. */
  @Nullable
  public StoredConsent findById(UUID id) {
    return first(
        jdbc.query("SELECT " + COLUMNS + " FROM consent_records WHERE id = ?", MAPPER, id));
  }

  @Nullable
  public ConsentRecord findOwnedForUpdate(UUID userId, UUID id) {
    StoredConsent stored =
        first(
            jdbc.query(
                "SELECT "
                    + COLUMNS
                    + " FROM consent_records WHERE id = ? AND user_id = ? FOR UPDATE",
                MAPPER,
                id,
                userId));
    return stored == null ? null : stored.record();
  }

  @Nullable
  public ConsentRecord findActive(UUID userId, ConsentKind kind, String textVersion) {
    StoredConsent stored =
        first(
            jdbc.query(
                "SELECT "
                    + COLUMNS
                    + " FROM consent_records WHERE user_id = ? AND kind = ? AND text_version = ?"
                    + " AND withdrawn_at IS NULL",
                MAPPER,
                userId,
                kind.name(),
                textVersion));
    return stored == null ? null : stored.record();
  }

  public void insert(UUID userId, ConsentRecord record) {
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
        record.id(),
        userId,
        record.kind().name(),
        record.textVersion(),
        utc(record.agreedAt()),
        utc(record.withdrawnAt()),
        utc(record.withdrawalObservedAt()),
        utc(record.serverReceivedAt()));
  }

  public void markWithdrawn(UUID id, Instant withdrawnAt, Instant observedAt) {
    jdbc.update(
        "UPDATE consent_records SET withdrawn_at = ?, withdrawal_observed_at = ? WHERE id = ? AND"
            + " withdrawn_at IS NULL",
        utc(withdrawnAt),
        utc(observedAt),
        id);
  }

  @Nullable
  private static StoredConsent first(List<StoredConsent> rows) {
    return rows.isEmpty() ? null : rows.get(0);
  }

  @Nullable
  private static OffsetDateTime utc(@Nullable Instant instant) {
    return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
  }

  @Nullable
  private static Instant instant(ResultSet rs, String column) throws SQLException {
    OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
    return value == null ? null : value.toInstant();
  }
}
