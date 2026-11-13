package com.learnrun.weight;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.math.BigDecimal;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** V52 체중 진입 지점 PROFILE(019 FR-018). 기존 규칙은 그대로 두고 직접 입력에만 PROFILE을 더한다. */
class WeightProfileEntryMigrationTest {
  @Test
  void 직접_입력에만_PROFILE_진입_지점을_받는다() {
    DataSource db = EmbeddedPostgresSupport.newDatabase();
    JdbcTemplate jdbc = new JdbcTemplate(db);
    EmbeddedPostgresSupport.flyway(db, "51").migrate();
    UUID user = insertUser(jdbc);
    assertThrows(
        DataIntegrityViolationException.class,
        () -> insert(jdbc, user, "70.5", "MANUAL", "PROFILE", null, 1));

    var result = EmbeddedPostgresSupport.flyway(db).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("52")));
    assertDoesNotThrow(() -> insert(jdbc, user, "70.5", "MANUAL", "PROFILE", null, 2));
    assertDoesNotThrow(() -> insert(jdbc, user, "71", "MANUAL", "RECORDS", null, 3));
    assertDoesNotThrow(
        () -> insert(jdbc, user, "70.123", "HEALTH_CONNECT", "HEALTH_CONNECT", "hc-1", 4));
    // 직접 입력 규칙(0.1kg 단위)과 Health Connect 짝 규칙은 그대로다.
    assertThrows(
        DataIntegrityViolationException.class,
        () -> insert(jdbc, user, "70.25", "MANUAL", "PROFILE", null, 5));
    assertThrows(
        DataIntegrityViolationException.class,
        () -> insert(jdbc, user, "70", "HEALTH_CONNECT", "PROFILE", "hc-2", 6));
    assertThrows(
        DataIntegrityViolationException.class,
        () -> insert(jdbc, user, "70", "MANUAL", "UNKNOWN", null, 7));
  }

  private static UUID insertUser(JdbcTemplate jdbc) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '체중러너', now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "weight-profile-" + id);
    return id;
  }

  private static void insert(
      JdbcTemplate jdbc,
      UUID user,
      String weight,
      String source,
      String entry,
      String external,
      long seq) {
    jdbc.update(
        """
        INSERT INTO weight_records (id, user_id, measured_at, measured_at_exact, zone_id, local_date,
          weight_kg, source, entry_point, external_record_id, created_at, updated_at, change_seq)
        VALUES (?, ?, '2026-11-13T00:00:00Z', '2026-11-13T00:00:00Z', '+09:00', '2026-11-13',
          ?, ?, ?, ?, now(), now(), ?)
        """,
        UUID.randomUUID(),
        user,
        new BigDecimal(weight),
        source,
        entry,
        external,
        seq);
  }
}
