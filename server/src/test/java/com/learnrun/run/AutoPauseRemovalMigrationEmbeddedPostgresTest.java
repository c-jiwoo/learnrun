package com.learnrun.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSupport;
import com.learnrun.support.TestObjectMapper;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V44 자동 일시정지 제거(2026-11-06, S15P31E104-459). V43까지 저장한 프로필 설정 열과 시작 조건의 autoPause 키를 지우고, 자동 일시정지로
 * 남은 일시정지는 시각을 그대로 둔 채 종류만 MANUAL로 바꾼다.
 */
class AutoPauseRemovalMigrationEmbeddedPostgresTest {
  @Test
  void V43까지의_자동_일시정지_값은_빠지고_일시정지는_MANUAL로_남는다() throws Exception {
    DataSource db = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(db, "43").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(db);
    UUID user = insertUser(jdbc);
    jdbc.update(
        """
        INSERT INTO user_profiles (user_id, default_phone_position, auto_pause, updated_at)
        VALUES (?, 'POCKET', false, now())
        """,
        user);
    UUID withAuto = UUID.randomUUID();
    UUID withoutPause = UUID.randomUUID();
    insertRun(
        jdbc,
        withAuto,
        user,
        """
        {"kind": "MAINTENANCE", "autoPause": true}
        """,
        """
        {"distanceMeters": 4200.5, "movingMs": 1500000,
         "pauses": [
           {"startedAt": "2026-10-19T09:10:00Z", "endedAt": "2026-10-19T09:10:10Z", "kind": "AUTO"},
           {"startedAt": "2026-10-19T09:20:00Z", "endedAt": null, "kind": "MANUAL"}
         ],
         "segments": [{"seq": 0, "kind": "STOPPED_EXCLUDED", "startedAt": "2026-10-19T09:15:00Z"}]}
        """);
    insertRun(
        jdbc,
        withoutPause,
        user,
        """
        {"kind": "MAINTENANCE"}
        """,
        """
        {"distanceMeters": 5000.0, "movingMs": 1800000, "pauses": []}
        """);

    var result = EmbeddedPostgresSupport.flyway(db).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("44")));
    // 프로필 설정 열은 없다.
    assertThrows(
        DataAccessException.class,
        () -> jdbc.queryForObject("SELECT auto_pause FROM user_profiles", Boolean.class));
    assertEquals(
        "POCKET",
        jdbc.queryForObject(
            "SELECT default_phone_position FROM user_profiles WHERE user_id = ?",
            String.class,
            user));
    // 시작 조건에서 autoPause 키만 빠진다.
    JsonNode start = json(jdbc, "start_snapshot", withAuto);
    assertFalse(start.has("autoPause"));
    assertEquals("MAINTENANCE", start.get("kind").asText());
    // 일시정지는 순서·시각을 그대로 두고 종류만 MANUAL로 바뀐다. 구간과 나머지 값은 그대로다.
    JsonNode tracking = json(jdbc, "tracking", withAuto);
    assertEquals(2, tracking.get("pauses").size());
    assertEquals("MANUAL", tracking.get("pauses").get(0).get("kind").asText());
    assertEquals("2026-10-19T09:10:00Z", tracking.get("pauses").get(0).get("startedAt").asText());
    assertEquals("2026-10-19T09:10:10Z", tracking.get("pauses").get(0).get("endedAt").asText());
    assertEquals("MANUAL", tracking.get("pauses").get(1).get("kind").asText());
    assertTrue(tracking.get("pauses").get(1).get("endedAt").isNull());
    assertEquals("STOPPED_EXCLUDED", tracking.get("segments").get(0).get("kind").asText());
    assertEquals(4200.5, tracking.get("distanceMeters").asDouble());
    assertEquals(1500000, tracking.get("movingMs").asLong());
    // 자동 일시정지가 없던 run은 그대로다.
    JsonNode untouched = json(jdbc, "tracking", withoutPause);
    assertEquals(0, untouched.get("pauses").size());
    assertEquals(5000.0, untouched.get("distanceMeters").asDouble());
    assertFalse(json(jdbc, "start_snapshot", withoutPause).has("autoPause"));
  }

  private static JsonNode json(JdbcTemplate jdbc, String column, UUID run) throws Exception {
    return TestObjectMapper.instance.readTree(
        jdbc.queryForObject(
            "SELECT " + column + "::text FROM runs WHERE id = ?", String.class, run));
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
        "auto-pause-removal-" + id);
    return id;
  }

  private static void insertRun(
      JdbcTemplate jdbc, UUID run, UUID owner, String startSnapshot, String tracking) {
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, tracking, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', now(), 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', ?::jsonb, ?::jsonb, now())
        """,
        run,
        owner,
        startSnapshot,
        tracking);
  }
}
