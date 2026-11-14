package com.learnrun.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSupport;
import com.learnrun.support.TestObjectMapper;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V43 인터벌 러닝 제거(2026-11-05, 007 T050). V42까지 저장한 인터벌 run·XP·주간 안내·알림 기록을 유지 달리기로 바꾸고, 기록 값과 받은 XP
 * 양·완료 수는 그대로 두며, 인터벌 값은 지운다.
 */
class IntervalRemovalMigrationEmbeddedPostgresTest {
  @Test
  void V42까지의_인터벌_기록은_유지_달리기로_바뀌고_인터벌_값만_빠진다() throws Exception {
    DataSource db = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(db, "42").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(db);
    UUID user = insertUser(jdbc);
    UUID interval = UUID.randomUUID();
    UUID maintenance = UUID.randomUUID();
    insertRun(
        jdbc,
        interval,
        user,
        "INTERVAL",
        """
        {"distanceMeters": 4200.5, "movingMs": 1500000, "completed": true,
         "intervals": [{"index": 0, "kind": "FAST"}],
         "intervalSummary": {"completed": true, "passed": true}}
        """);
    insertRun(
        jdbc,
        maintenance,
        user,
        "MAINTENANCE",
        """
        {"distanceMeters": 5000.0, "movingMs": 1800000, "completed": true, "intervals": null}
        """);
    jdbc.update(
        """
        INSERT INTO xp_awards (id, user_id, run_id, run_kind, lines, amount, belonging_week,
            rule_version, earned_at, updated_at)
        VALUES (?, ?, ?, 'INTERVAL', '[{"reason": "INTERVAL_COMPLETE", "amount": 10}]', 10,
            DATE '2026-10-19', '1.0.0', now(), now())
        """,
        UUID.randomUUID(),
        user,
        interval);
    jdbc.update(
        "UPDATE runs SET report = ?::jsonb WHERE id = ?",
        """
        {"perceivedExertion": 3, "inRangeTimeRatio": null, "passed": true, "splitPaceCv": 0.04}
        """,
        interval);
    jdbc.update(
        "UPDATE runs SET report = ?::jsonb WHERE id = ?",
        """
        {"perceivedExertion": 2, "inRangeTimeRatio": 0.8, "passed": true}
        """,
        maintenance);
    long changeSeqBefore =
        jdbc.queryForObject(
            "SELECT change_seq FROM xp_awards WHERE run_id = ?", Long.class, interval);
    jdbc.update(
        """
        INSERT INTO weekly_run_guides (user_id, week_start, zone_id, weekly_frequency, axis,
            slot_kinds, recognized_run_ids, created_at, updated_at)
        VALUES (?, DATE '2026-10-19', 'Asia/Seoul', 3, 'DURATION',
            ARRAY['MAINTENANCE', 'INTERVAL', 'CHALLENGE'], ARRAY[?, ?]::uuid[], now(), now())
        """,
        user,
        interval,
        maintenance);
    jdbc.update(
        """
        INSERT INTO reminder_logs (user_id, device_id, local_date, fired_at, scheduled_for,
            outcome, run_kind_shown, lookback_included, exact, received_at)
        VALUES (?, ?, DATE '2026-10-20', now(), now(), 'SKIPPED_RAN_TODAY', 'INTERVAL', false, true, now())
        """,
        user,
        UUID.randomUUID());
    jdbc.update(
        """
        INSERT INTO weekly_reports (user_id, week_start, zone_id, summary, picks, included_run_ids,
            ai_status, aggregated_at, first_generated_at, notify_state, revision, change_seq, updated_at)
        VALUES (?, DATE '2026-10-19', 'Asia/Seoul', '{}',
            ?::jsonb, ARRAY[?, ?]::uuid[], 'PENDING', now(), now(), 'WAITING', 0, 1, now())
        """,
        user,
        """
        [{"role": "BEST", "runId": "%s", "ordinal": 1, "kind": "INTERVAL", "verdict": "PASSED"},
         {"role": "WORST", "runId": "%s", "ordinal": 2, "kind": "MAINTENANCE", "verdict": "FAILED"}]
        """
            .formatted(interval, maintenance),
        interval,
        maintenance);

    var result = EmbeddedPostgresSupport.flyway(db).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("43")));
    assertEquals(
        "MAINTENANCE",
        jdbc.queryForObject("SELECT kind FROM runs WHERE id = ?", String.class, interval));
    assertEquals(
        "MAINTENANCE",
        jdbc.queryForObject(
            "SELECT start_snapshot ->> 'kind' FROM runs WHERE id = ?", String.class, interval));
    JsonNode tracking = tracking(jdbc, interval);
    assertFalse(tracking.has("intervals"));
    assertFalse(tracking.has("intervalSummary"));
    assertEquals(4200.5, tracking.get("distanceMeters").asDouble());
    assertEquals(1500000, tracking.get("movingMs").asLong());
    assertTrue(tracking.get("completed").asBoolean());
    // 구간 달성률로 낸 통과 값은 비우고 나머지 report 값은 그대로 둔다. 원래 유지 달리기 report는 바꾸지 않는다.
    JsonNode report = report(jdbc, interval);
    assertTrue(report.get("passed").isNull());
    assertEquals(3, report.get("perceivedExertion").asInt());
    assertEquals(0.04, report.get("splitPaceCv").asDouble());
    assertTrue(report(jdbc, maintenance).get("passed").asBoolean());
    // 인터벌이 아니던 run에도 1.0.0부터 있던 intervals 키를 지운다.
    assertFalse(tracking(jdbc, maintenance).has("intervals"));
    assertEquals(5000.0, tracking(jdbc, maintenance).get("distanceMeters").asDouble());

    assertEquals(
        List.of("MAINTENANCE", "10", "MAINTENANCE_COMPLETE", "10", "1.0.0"),
        jdbc.queryForObject(
            """
            SELECT run_kind, amount, lines -> 0 ->> 'reason', lines -> 0 ->> 'amount', rule_version
            FROM xp_awards WHERE run_id = ?
            """,
            (rs, i) ->
                List.of(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getString(5)),
            interval));
    assertTrue(
        jdbc.queryForObject(
                "SELECT change_seq FROM xp_awards WHERE run_id = ?", Long.class, interval)
            > changeSeqBefore);

    assertEquals(
        List.of("MAINTENANCE", "MAINTENANCE", "CHALLENGE"),
        List.of(
            (String[])
                jdbc.queryForObject(
                    "SELECT slot_kinds FROM weekly_run_guides WHERE user_id = ?",
                    (rs, i) -> rs.getArray(1).getArray(),
                    user)));
    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT completed_runs FROM weekly_run_guides WHERE user_id = ?", Integer.class, user));
    assertEquals(
        "MAINTENANCE",
        jdbc.queryForObject(
            "SELECT run_kind_shown FROM reminder_logs WHERE user_id = ?", String.class, user));
    // 주간 리포트 짚어보기 카드의 종류만 바꾸고, 판정은 그대로 두며 앱이 다시 받도록 순번을 올린다.
    assertEquals(
        List.of("MAINTENANCE", "PASSED", "MAINTENANCE", "FAILED", "1", "2"),
        jdbc.queryForObject(
            """
            SELECT picks -> 0 ->> 'kind', picks -> 0 ->> 'verdict', picks -> 1 ->> 'kind',
                picks -> 1 ->> 'verdict', revision::text, change_seq::text
            FROM weekly_reports WHERE user_id = ?
            """,
            (rs, i) ->
                List.of(
                    rs.getString(1),
                    rs.getString(2),
                    rs.getString(3),
                    rs.getString(4),
                    rs.getString(5),
                    rs.getString(6)),
            user));

    // 인터벌 값은 더 받지 않는다.
    assertThrows(
        DataAccessException.class,
        () -> insertRun(jdbc, UUID.randomUUID(), user, "INTERVAL", "{}"));
    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("UPDATE xp_awards SET run_kind = 'INTERVAL' WHERE run_id = ?", interval));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE weekly_run_guides SET slot_kinds = ARRAY['INTERVAL', 'MAINTENANCE', 'CHALLENGE']"
                    + " WHERE user_id = ?",
                user));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE reminder_logs SET run_kind_shown = 'INTERVAL' WHERE user_id = ?", user));
  }

  private static JsonNode tracking(JdbcTemplate jdbc, UUID run) throws Exception {
    return TestObjectMapper.instance.readTree(
        jdbc.queryForObject("SELECT tracking::text FROM runs WHERE id = ?", String.class, run));
  }

  private static JsonNode report(JdbcTemplate jdbc, UUID run) throws Exception {
    return TestObjectMapper.instance.readTree(
        jdbc.queryForObject("SELECT report::text FROM runs WHERE id = ?", String.class, run));
  }

  private static UUID insertUser(JdbcTemplate jdbc) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "interval-removal-" + id);
    return id;
  }

  private static void insertRun(
      JdbcTemplate jdbc, UUID run, UUID owner, String kind, String tracking) {
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, tracking, updated_at)
        VALUES (?, ?, '1.1.0', ?, 'PHONE', now(), 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', jsonb_build_object('kind', ?::text), ?::jsonb, now())
        """,
        run,
        owner,
        kind,
        kind,
        tracking);
  }
}
