package com.learnrun.training;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 같은 동의 기간 안의 살아 있는 기록만 시작 순서대로 잇는다. 원본이 삭제돼도 보관 중인 값으로 연결한다. */
@Component
@RequiredArgsConstructor
public class NextRunLinker {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;
  private final Clock clock;

  @SneakyThrows
  void relink(UUID pseudonym) {
    var rows =
        jdbc.query(
            """
            SELECT r.source_ref_key, r.run_started_at, t.start_conditions::text, t.outcome::text
            FROM training_link.pseudonym_run_links r
            JOIN training_link.pseudonym_links p ON p.id = r.pseudonym_link_id
            LEFT JOIN training.training_records t ON t.source_ref_key = r.source_ref_key AND t.expires_at > ?
            WHERE p.pseudonym_key = ? AND p.revoked_at IS NULL AND p.purge_due_at IS NULL
            ORDER BY r.run_started_at, r.run_id
            """,
            (rs, n) ->
                new Point(
                    rs.getObject("source_ref_key", UUID.class),
                    rs.getObject("run_started_at", OffsetDateTime.class).toInstant(),
                    rs.getString("start_conditions"),
                    rs.getString("outcome")),
            clock.instant().atOffset(ZoneOffset.UTC),
            pseudonym);
    // 삭제 대기·만료 기록을 연결 대상으로 남기지 않는다.
    jdbc.update(
        """
        UPDATE training.training_records t SET next_run = NULL, updated_at = ?
        WHERE pseudonym_key = ? AND next_run IS NOT NULL AND
        (expires_at <= ? OR EXISTS (
          SELECT FROM training_link.pseudonym_links p WHERE p.pseudonym_key = t.pseudonym_key
          AND (p.revoked_at IS NOT NULL OR p.purge_due_at IS NOT NULL)))
        """,
        clock.instant().atOffset(ZoneOffset.UTC),
        pseudonym,
        clock.instant().atOffset(ZoneOffset.UTC));
    Instant previous = null;
    for (int i = 0; i < rows.size(); i++) {
      var row = rows.get(i);
      // 만료된 기록의 private 표식도 순서에 남겨 앞뒤 기록을 건너 연결하지 않는다.
      if (row.conditions() == null) {
        previous = null;
        continue;
      }
      Instant at = row.at();
      ObjectNode next = null;
      if (i + 1 < rows.size() && rows.get(i + 1).conditions() != null) {
        var following = rows.get(i + 1);
        var conditions = mapper.readTree(following.conditions());
        var outcome = mapper.readTree(following.outcome());
        next = mapper.createObjectNode();
        next.put("sourceRefKey", following.sourceRef().toString());
        for (String field :
            new String[] {
              "kind", "journeyKind", "journeyRefKey", "currentStage", "selectedStage", "goal"
            }) next.set(field, conditions.get(field));
        for (String field : new String[] {"inRangeTimeRatio", "passed", "perceivedExertion"})
          next.set(field, outcome.get(field));
      }
      Integer days =
          previous == null ? null : Math.toIntExact(ChronoUnit.DAYS.between(previous, at));
      String nextJson = next == null ? null : next.toString();
      jdbc.update(
          """
          UPDATE training.training_records
          SET sequence_index = ?, days_since_previous = ?, next_run = ?::jsonb, updated_at = ?
          WHERE source_ref_key = ? AND (sequence_index IS DISTINCT FROM ?
            OR days_since_previous IS DISTINCT FROM ? OR next_run IS DISTINCT FROM ?::jsonb)
          """,
          i,
          days,
          nextJson,
          clock.instant().atOffset(ZoneOffset.UTC),
          row.sourceRef(),
          i,
          days,
          nextJson);
      previous = at;
    }
  }

  private record Point(UUID sourceRef, Instant at, String conditions, String outcome) {}
}
