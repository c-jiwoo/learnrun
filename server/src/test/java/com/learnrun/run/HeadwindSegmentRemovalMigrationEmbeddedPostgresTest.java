package com.learnrun.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSupport;
import com.learnrun.support.TestObjectMapper;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** V59 맞바람 구간 저장 제거(S15P31E104-622). 저장된 tracking에서 HEADWIND 구간과 맞바람 전용 키를 지우고 다른 구간과 값은 그대로 둔다. */
class HeadwindSegmentRemovalMigrationEmbeddedPostgresTest {
  @Test
  void V58까지의_맞바람_구간은_빠지고_다른_구간은_남는다() throws Exception {
    DataSource db = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(db, "58").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(db);
    UUID user = insertUser(jdbc);
    UUID run = UUID.randomUUID();
    UUID onlyHeadwind = UUID.randomUUID();
    insertRun(
        jdbc,
        run,
        user,
        """
        {"distanceMeters": 4200.5, "segments": [
          {"seq": 0, "kind": "SIGNAL_LOST", "startedAt": "2026-10-19T09:01:00Z", "endedAt": "2026-10-19T09:01:30Z",
           "headingDegrees": null, "headwindMps": null, "announced": false},
          {"seq": 1, "kind": "HEADWIND", "startedAt": "2026-10-19T09:05:00Z", "endedAt": "2026-10-19T09:06:00Z",
           "headingDegrees": 270.0, "headwindMps": 6.0, "announced": true},
          {"seq": 2, "kind": "APP_GAP", "startedAt": "2026-10-19T09:10:00Z", "endedAt": "2026-10-19T09:11:00Z",
           "headingDegrees": null, "headwindMps": null, "announced": false}
        ]}
        """);
    insertRun(
        jdbc,
        onlyHeadwind,
        user,
        """
        {"distanceMeters": 3000.0, "segments": [
          {"seq": 0, "kind": "HEADWIND", "startedAt": "2026-10-19T09:05:00Z", "endedAt": "2026-10-19T09:06:00Z",
           "headingDegrees": 90.0, "headwindMps": 5.0, "announced": false}
        ]}
        """);

    var result = EmbeddedPostgresSupport.flyway(db).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("59")));
    JsonNode tracking = tracking(jdbc, run);
    JsonNode segments = tracking.get("segments");
    assertEquals(2, segments.size());
    assertEquals("SIGNAL_LOST", segments.get(0).get("kind").asText());
    assertEquals(2, segments.get(1).get("seq").asInt());
    assertEquals("APP_GAP", segments.get(1).get("kind").asText());
    assertFalse(segments.get(0).has("headingDegrees"));
    assertFalse(segments.get(0).has("headwindMps"));
    assertFalse(segments.get(0).has("announced"));
    assertEquals(4200.5, tracking.get("distanceMeters").asDouble());
    assertEquals(0, tracking(jdbc, onlyHeadwind).get("segments").size());
  }

  private static JsonNode tracking(JdbcTemplate jdbc, UUID run) throws Exception {
    return TestObjectMapper.instance.readTree(
        jdbc.queryForObject("SELECT tracking::text FROM runs WHERE id = ?", String.class, run));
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
        "headwind-removal-" + id);
    return id;
  }

  private static void insertRun(JdbcTemplate jdbc, UUID run, UUID owner, String tracking) {
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, tracking, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', now(), 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', '{"kind": "MAINTENANCE"}'::jsonb, ?::jsonb, now())
        """,
        run,
        owner,
        tracking);
  }
}
