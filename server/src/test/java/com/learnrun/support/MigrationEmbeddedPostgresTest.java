package com.learnrun.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** V1~V5 migration을 Docker 없이 실제 PostgreSQL 16(embedded)에 적용하고 핵심 제약을 확인한다. */
class MigrationEmbeddedPostgresTest {
  @Test
  @DisplayName("V1부터 V5까지 PostgreSQL 16에 적용된다")
  void appliesV1ToV5() {
    DataSource ds = EmbeddedPostgresSupport.newDatabase();
    MigrateResult result = EmbeddedPostgresSupport.flyway(ds).migrate();

    String serverVersion = EmbeddedPostgresSupport.serverVersion();
    assertTrue(serverVersion.startsWith("16."), serverVersion);
    assertEquals(
        List.of("1", "2", "3", "4", "5"),
        result.migrations.stream().map(it -> it.version).limit(5).toList());
    List<String> tables =
        new JdbcTemplate(ds)
            .queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' ORDER BY table_name",
                String.class);
    List<String> expected =
        List.of(
            "auth_sessions",
            "change_log",
            "check_ins",
            "consent_documents",
            "consent_records",
            "goal_change_reservations",
            "ladder_replacement_history",
            "ladder_reservations",
            "measurement_results",
            "run_calorie_estimates",
            "run_target_distance_measurements",
            "runs",
            "stage_states",
            "sync_mutations",
            "user_profiles",
            "users");
    assertTrue(tables.containsAll(expected), tables.toString());
  }

  @Test
  @DisplayName("동의 문구 seed는 종류별 1_0_0과 AI 피드백 1_1_0이고 AI 피드백만 가입 필수이며 효력은 AI 1_1_0이다")
  void consentSeed() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT kind, text_version, required_for_signup FROM consent_documents"
                + " ORDER BY kind, text_version");

    assertEquals(
        List.of("AI_FEEDBACK:1.0.0:true", "AI_FEEDBACK:1.1.0:true", "TRAINING:1.0.0:false"),
        rows.stream()
            .map(
                it ->
                    it.get("kind")
                        + ":"
                        + it.get("text_version")
                        + ":"
                        + it.get("required_for_signup"))
            .toList());
    // 1.1.0은 1.0.0과 같은 시각에 발효해 시각이 같으면 버전이 높은 행이 효력을 갖는다(S15P31E104-279).
    assertEquals(
        Set.of("1.1.0", "1.0.0"),
        Set.copyOf(
            jdbc.queryForList(
                "SELECT DISTINCT ON (kind) text_version FROM consent_documents"
                    + " ORDER BY kind, effective_at DESC, text_version DESC",
                String.class)));
  }

  @Test
  @DisplayName("1_1_0 이전에 만든 계정에도 accountHint가 채워진다")
  void backfillsAccountHint() {
    DataSource ds = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(ds, "3").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(ds);
    UUID userId = UUID.randomUUID();
    insertUser(jdbc, userId, false);

    EmbeddedPostgresSupport.flyway(ds).migrate();

    String hint =
        jdbc.queryForObject("SELECT account_hint FROM users WHERE id = ?", String.class, userId);
    assertTrue(Pattern.compile("^[0-9a-f]{16}$").matcher(hint).matches(), hint);
  }

  @Test
  @DisplayName("1_1_0 nullable 열과 contractVersion 허용값을 적용한다")
  void appliesNullableColumns() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID userId = UUID.randomUUID();
    insertUser(jdbc, userId, true);
    jdbc.update(
        "INSERT INTO user_profiles (user_id, default_phone_position, updated_at) VALUES (?, NULL, now())",
        userId);
    UUID runId = insertRun(jdbc, userId, "1.0.0");
    insertRun(jdbc, userId, "1.1.0");
    assertThrows(DataAccessException.class, () -> insertRun(jdbc, userId, "2.0.0"));

    UUID measurementId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters, end_reason,
            perceived_exertion, valid, measured_at, axis, estimated_target_time_ms, revision, updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1000, 3000, 'USER', 3, true, now(), 'RECORD', 1950000, 1, now())""",
        measurementId,
        userId,
        runId);
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, challenge_goal, target_pace,
            ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week, revision, updated_at)
        VALUES (?, 1, now(), 'RECORD', '{"axis":"RECORD","distanceMeters":3000}', NULL, '{"fastSecPerKm":360,"slowSecPerKm":420}',
            ?, 1, '{"axis":"RECORD","distanceMeters":3000}', ?, 0, DATE '2026-10-12', 1, now())""",
        userId,
        UUID.randomUUID(),
        measurementId);
    jdbc.update(
        "INSERT INTO check_ins (run_id, pain, fatigue, recorded_at, pain_areas) VALUES (?, true, 2, now(), ARRAY['KNEE', 'ANKLE'])",
        runId);

    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM stage_states WHERE challenge_goal IS NULL", Integer.class));
    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("UPDATE check_ins SET pain = false WHERE run_id = ?", runId));
  }

  @Test
  @DisplayName("다른 계정 행 참조·대기 예약 중복·교체 이력 수정을 DB가 막는다")
  void databaseConstraints() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = UUID.randomUUID();
    insertUser(jdbc, owner, true);
    UUID other = UUID.randomUUID();
    insertUser(jdbc, other, true);
    UUID ownersRun = insertRun(jdbc, owner, "1.1.0");

    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                """
                INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters, end_reason,
                    perceived_exertion, valid, measured_at, axis, revision, updated_at)
                VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1000, 3000, 'USER', 3, true, now(), 'RECORD', 1, now())""",
                UUID.randomUUID(),
                other,
                ownersRun));

    String pending =
        """
        INSERT INTO goal_change_reservations (id, user_id, field, previous_value, new_value, changed_at, effective_on, zone_id,
            status, revision, updated_at)
        VALUES (?, ?, 'WEEKLY_FREQUENCY', '3', '4', now(), DATE '2026-10-19', 'Asia/Seoul', 'PENDING', 1, now())""";
    jdbc.update(pending, UUID.randomUUID(), owner);
    assertThrows(DataAccessException.class, () -> jdbc.update(pending, UUID.randomUUID(), owner));

    UUID historyId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id, reason, reference_run_id,
            selected_at, applied_at, applied_week, previous_last_stage_number, new_start_stage_number, new_axis, new_goal,
            revision, updated_at)
        VALUES (?, ?, ?, ?, 'REASSESSMENT', ?, now(), now(), DATE '2026-10-19', 3, 4, 'RECORD',
            '{"axis":"RECORD","distanceMeters":5000}', 1, now())""",
        historyId,
        owner,
        UUID.randomUUID(),
        UUID.randomUUID(),
        ownersRun);
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE ladder_replacement_history SET new_start_stage_number = 9 WHERE id = ?",
                historyId));
    // 계정 삭제(cascade)로는 지워진다.
    jdbc.update("DELETE FROM users WHERE id = ?", owner);
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM ladder_replacement_history", Integer.class));
  }

  private void insertUser(JdbcTemplate jdbc, UUID id, boolean withHint) {
    String columns = withHint ? ", account_hint" : "";
    String values = withHint ? ", '0123456789abcdef'" : "";
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on%s)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE%s)"""
            .formatted(columns, values),
        id,
        "sub-" + id);
  }

  private UUID insertRun(JdbcTemplate jdbc, UUID userId, String contractVersion) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
            start_snapshot, updated_at)
        VALUES (?, ?, ?, 'ASSESSMENT', 'PHONE', TIMESTAMPTZ '2026-10-14 00:00:00+00', 'Asia/Seoul', DATE '2026-10-14',
            DATE '2026-10-12', '{}', now())""",
        id,
        userId,
        contractVersion);
    return id;
  }
}
