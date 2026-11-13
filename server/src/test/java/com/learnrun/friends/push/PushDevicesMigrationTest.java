package com.learnrun.friends.push;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** T062: V34 push_devices(data-model 10절). PK (user_id, device_id), token unique, 계정 삭제 cascade. */
class PushDevicesMigrationTest {
  @Test
  void 새_DB와_V30_DB_모두에_적용된다() {
    DataSource fresh = EmbeddedPostgresSupport.newDatabase();
    assertTrue(
        EmbeddedPostgresSupport.flyway(fresh).migrate().migrations.stream()
            .anyMatch(it -> it.version.equals("34")));

    DataSource upgrade = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(upgrade, "29").migrate();
    var upgraded = EmbeddedPostgresSupport.flyway(upgrade).migrate();
    assertTrue(upgraded.migrations.stream().anyMatch(it -> it.version.equals("34")));
  }

  @Test
  void 기기당_한_행이고_token은_계정을_넘어_하나다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID a = insertUser(jdbc);
    UUID b = insertUser(jdbc);
    UUID device = UUID.randomUUID();
    insertDevice(jdbc, a, device, "token-a");

    assertThrows(DataAccessException.class, () -> insertDevice(jdbc, a, device, "token-a2"));
    assertThrows(
        DataAccessException.class, () -> insertDevice(jdbc, b, UUID.randomUUID(), "token-a"));
    assertThrows(DataAccessException.class, () -> insertDevice(jdbc, b, UUID.randomUUID(), ""));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                """
                INSERT INTO push_devices (user_id, device_id, platform, fcm_token, app_version,
                    registered_at, last_seen_at) VALUES (?, ?, 'IOS', 't', '1', now(), now())""",
                b,
                UUID.randomUUID()));
  }

  @Test
  void 계정이_지워지면_기기도_지워진다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID a = insertUser(jdbc);
    insertDevice(jdbc, a, UUID.randomUUID(), "token-" + a);

    jdbc.update("DELETE FROM users WHERE id = ?", a);

    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM push_devices WHERE user_id = ?", Integer.class, a));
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
        "push-" + id);
    return id;
  }

  private static void insertDevice(JdbcTemplate jdbc, UUID user, UUID device, String token) {
    jdbc.update(
        """
        INSERT INTO push_devices (user_id, device_id, platform, fcm_token, app_version,
            registered_at, last_seen_at) VALUES (?, ?, 'ANDROID', ?, '1.0.0', now(), now())""",
        user,
        device,
        token);
  }
}
