package com.learnrun.weight;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.support.PostgresIntegrationTest;
import java.math.BigDecimal;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class WeightMigrationTest extends PostgresIntegrationTest {
  @Test
  void V31_preservesV29DataAndEnforcesWeightConstraintsOnPostgres16() {
    // 앱 DB와 분리한 schema에서 실제 V29 데이터에 V31을 적용한다. V30은 별도 작업 소유다.
    String schema = "weight_upgrade_" + UUID.randomUUID().toString().replace("-", "");
    String url = postgres.getJdbcUrl();
    var ds =
        new DriverManagerDataSource(
            url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema,
            postgres.getUsername(),
            postgres.getPassword());
    JdbcTemplate upgrade = new JdbcTemplate(ds);
    Flyway.configure()
        .dataSource(ds)
        .schemas(schema)
        .defaultSchema(schema)
        .locations("classpath:db/migration")
        .target("29")
        .load()
        .migrate();
    UUID user = UUID.randomUUID();
    UUID run = UUID.randomUUID();
    try {
      upgrade.update(
          """
          INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
          VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), current_date, '0123456789abcdef')
          """,
          user,
          "weight-upgrade-" + user);
      upgrade.update(
          """
          INSERT INTO user_profiles (user_id, current_weight_kg, default_phone_position, updated_at)
          VALUES (?, 65.5, NULL, now())
          """,
          user);
      upgrade.update(
          """
          INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, judgement_status, start_snapshot, updated_at)
          VALUES (?, ?, '1.1.0', 'ASSESSMENT', 'PHONE', '2026-10-19T00:00:00Z', 'UTC',
            '2026-10-19', '2026-10-19', 'PENDING', '{"weightKg":65.5}', now())
          """,
          run,
          user);
      String beforeUser =
          upgrade.queryForObject(
              "SELECT to_jsonb(r)::text FROM users r WHERE id = ?", String.class, user);
      String beforeProfile =
          upgrade.queryForObject(
              "SELECT to_jsonb(r)::text FROM user_profiles r WHERE user_id = ?",
              String.class,
              user);
      String beforeRun =
          upgrade.queryForObject(
              "SELECT to_jsonb(r)::text FROM runs r WHERE id = ?", String.class, run);
      var result =
          Flyway.configure()
              .dataSource(ds)
              .schemas(schema)
              .defaultSchema(schema)
              .locations("classpath:db/migration")
              .target("31")
              .load()
              .migrate();
      assertTrue(result.migrationsExecuted >= 1);
      assertEquals("31", result.targetSchemaVersion);
      assertEquals(
          beforeUser,
          upgrade.queryForObject(
              "SELECT to_jsonb(r)::text FROM users r WHERE id = ?", String.class, user));
      assertEquals(
          beforeProfile,
          upgrade.queryForObject(
              "SELECT to_jsonb(r)::text FROM user_profiles r WHERE user_id = ?",
              String.class,
              user));
      assertEquals(
          beforeRun,
          upgrade.queryForObject(
              "SELECT to_jsonb(r)::text FROM runs r WHERE id = ?", String.class, run));
      insert(upgrade, user, UUID.randomUUID(), "30", "MANUAL", "ONBOARDING", null, 1);
      insert(upgrade, user, UUID.randomUUID(), "200", "MANUAL", "RECORDS", null, 2);
      UUID hc = UUID.randomUUID();
      insert(
          upgrade,
          user,
          hc,
          "70.1234567890123456789",
          "HEALTH_CONNECT",
          "HEALTH_CONNECT",
          "external",
          3);
      assertEquals(
          0,
          new BigDecimal("70.1234567890123456789")
              .compareTo(
                  upgrade.queryForObject(
                      "SELECT weight_kg FROM weight_records WHERE id = ?", BigDecimal.class, hc)));
      for (String invalid : new String[] {"29.9", "200.1", "70.25"}) {
        assertThrows(
            DataAccessException.class,
            () -> insert(upgrade, user, UUID.randomUUID(), invalid, "MANUAL", "RECORDS", null, 4));
      }
      assertThrows(
          DataAccessException.class,
          () ->
              insert(upgrade, user, UUID.randomUUID(), "70", "MANUAL", "HEALTH_CONNECT", null, 4));
      assertThrows(
          DataAccessException.class,
          () ->
              insert(
                  upgrade,
                  user,
                  UUID.randomUUID(),
                  "70",
                  "HEALTH_CONNECT",
                  "HEALTH_CONNECT",
                  null,
                  4));
      assertThrows(
          DataAccessException.class,
          () ->
              insert(
                  upgrade,
                  user,
                  UUID.randomUUID(),
                  "70",
                  "HEALTH_CONNECT",
                  "HEALTH_CONNECT",
                  "external",
                  4));
      assertThrows(
          DataAccessException.class,
          () -> insert(upgrade, user, UUID.randomUUID(), "70", "MANUAL", "RECORDS", null, 3));
      assertThrows(
          DataAccessException.class,
          () ->
              insert(
                  upgrade,
                  UUID.randomUUID(),
                  UUID.randomUUID(),
                  "70",
                  "MANUAL",
                  "RECORDS",
                  null,
                  4));
      assertEquals(3, upgrade.queryForObject("SELECT count(*) FROM weight_records", Integer.class));
      upgrade.update("DELETE FROM users WHERE id = ?", user);
      assertEquals(0, upgrade.queryForObject("SELECT count(*) FROM weight_records", Integer.class));
    } finally {
      // schema 이름은 위에서 생성한 UUID만 포함한다.
      jdbc.execute("DROP SCHEMA " + schema + " CASCADE");
    }
  }

  private void insert(
      JdbcTemplate db,
      UUID user,
      UUID id,
      String weight,
      String source,
      String entry,
      String external,
      long seq) {
    db.update(
        """
        INSERT INTO weight_records (id, user_id, measured_at, measured_at_exact, zone_id, local_date,
          weight_kg, source, entry_point, external_record_id, created_at, updated_at, change_seq)
        VALUES (?, ?, '2026-10-19T00:00:00Z', '2026-10-19T00:00:00Z', '+09:00', '2026-10-19',
          ?, ?, ?, ?, now(), now(), ?)
        """,
        id,
        user,
        new BigDecimal(weight),
        source,
        entry,
        external,
        seq);
  }
}
