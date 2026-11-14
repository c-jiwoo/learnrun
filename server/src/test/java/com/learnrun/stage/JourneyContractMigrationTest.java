package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V45 공통 계약 1.6.0 여정(001 T226, data-model 4-1·3·8-1·10·11절). V44 DB에서 올려도 기존 행은 새 열이 null로 남고, 새 표와
 * 이력 제약이 여정 규칙을 지킨다.
 */
class JourneyContractMigrationTest {
  private static final String WEEK = "DATE '2026-10-19'";
  private static final String GOAL = "'{\"axis\": \"DURATION\", \"durationMs\": 1800000}'";

  @Test
  void V44에서_올리면_기존_스테이지_예약_이력은_새_열이_null이고_값은_그대로다() {
    DataSource dataSource = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(dataSource, "44").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    UUID owner = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);
    UUID measurement = insertMeasurement(jdbc, owner, run);
    UUID ladder = UUID.randomUUID();
    insertStage(jdbc, owner, measurement, ladder, 5);
    UUID reservation = insertReservation(jdbc, owner, measurement);
    UUID history = insertLegacyHistory(jdbc, owner, run, ladder, 4, 5);

    var result = EmbeddedPostgresSupport.flyway(dataSource).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("45")));
    Map<String, Object> stage =
        jdbc.queryForMap(
            "SELECT current_stage_number, journey_id, journey_kind FROM stage_states WHERE user_id = ?",
            owner);
    assertEquals(5, stage.get("current_stage_number"));
    assertEquals(null, stage.get("journey_id"));
    assertEquals(null, stage.get("journey_kind"));
    Map<String, Object> reserved =
        jdbc.queryForMap(
            "SELECT status, applied_journey_id, journey_kind FROM ladder_reservations WHERE id = ?",
            reservation);
    assertEquals("AWAITING_SELECTION", reserved.get("status"));
    assertEquals(null, reserved.get("applied_journey_id"));
    assertEquals(null, reserved.get("journey_kind"));
    Map<String, Object> replaced =
        jdbc.queryForMap(
            """
            SELECT new_start_stage_number, previous_journey_id, new_journey_id, new_journey_kind,
                reference_measurement_id
            FROM ladder_replacement_history WHERE id = ?
            """,
            history);
    assertEquals(5, replaced.get("new_start_stage_number"));
    assertEquals(null, replaced.get("previous_journey_id"));
    assertEquals(null, replaced.get("new_journey_id"));
    assertEquals(null, replaced.get("new_journey_kind"));
    assertEquals(null, replaced.get("reference_measurement_id"));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM journeys", Integer.class));
  }

  @Test
  void 진행_중인_여정은_사용자당_하나이고_끝난_여정은_여러_개다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID other = insertUser(jdbc);
    insertJourney(jdbc, owner, "now() - interval '2 days'", "'NEXT_JOURNEY'", 30);
    insertJourney(jdbc, owner, "now() - interval '1 day'", "'GOAL_CHANGE'", 12);
    insertJourney(jdbc, owner, null, null, 12);
    insertJourney(jdbc, other, null, null, 1);

    assertThrows(DataAccessException.class, () -> insertJourney(jdbc, owner, null, null, 12));
    // 종료 시각과 사유는 함께 채운다.
    assertThrows(
        DataAccessException.class,
        () -> insertJourney(jdbc, owner, "now() - interval '3 days'", null, 12));
    assertThrows(
        DataAccessException.class, () -> insertJourney(jdbc, other, null, "'NEXT_JOURNEY'", 12));
    // 스테이지 수는 1~30이다.
    assertThrows(
        DataAccessException.class, () -> insertJourney(jdbc, owner, "now()", "'NEXT_JOURNEY'", 0));
    assertThrows(
        DataAccessException.class, () -> insertJourney(jdbc, owner, "now()", "'NEXT_JOURNEY'", 31));
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT count(*) FROM journeys WHERE user_id = ?", Integer.class, owner));
  }

  @Test
  void 여정이_있는_이력은_스테이지_1에서_시작하고_없는_이력만_이어_붙인_번호를_쓴다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);
    UUID ladder = UUID.randomUUID();

    insertJourneyHistory(jdbc, owner, "NEXT_JOURNEY", run, null, ladder, 30, 1, "EXTEND");
    insertLegacyHistory(jdbc, owner, run, ladder, 8, 9);

    assertThrows(
        DataAccessException.class,
        () ->
            insertJourneyHistory(jdbc, owner, "NEXT_JOURNEY", run, null, ladder, 30, 31, "EXTEND"));
    assertThrows(
        DataAccessException.class, () -> insertLegacyHistory(jdbc, owner, run, ladder, 8, 1));
    // 여정 id와 종류는 함께 채운다.
    assertThrows(
        DataAccessException.class,
        () -> insertJourneyHistory(jdbc, owner, "NEXT_JOURNEY", run, null, ladder, 30, 1, null));
  }

  @Test
  void NEXT_JOURNEY는_깬_run이_필요하고_즉시_목표_변경은_측정을_근거로_받는다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);
    UUID measurement = insertMeasurement(jdbc, owner, insertRun(jdbc, owner));
    UUID ladder = UUID.randomUUID();

    assertThrows(
        DataAccessException.class,
        () ->
            insertJourneyHistory(
                jdbc, owner, "NEXT_JOURNEY", null, measurement, ladder, 30, 1, "HOLD"));
    insertJourneyHistory(jdbc, owner, "NEXT_JOURNEY", run, measurement, ladder, 30, 1, "HOLD");
    // NEXT_JOURNEY는 1.6.0에 생긴 사유라 여정 필드 없이 이어 붙인 번호로는 넣을 수 없다.
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                """
                INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id, reason,
                    reference_run_id, selected_at, applied_at, applied_week, previous_last_stage_number,
                    new_start_stage_number, new_axis, new_goal, revision, updated_at)
                VALUES (?, ?, ?, ?, 'NEXT_JOURNEY', ?, now(), now(), %s, 30, 31, 'DURATION', %s, 0, now())
                """
                    .formatted(WEEK, GOAL),
                UUID.randomUUID(),
                owner,
                ladder,
                UUID.randomUUID(),
                run));
    insertJourneyHistory(jdbc, owner, "GOAL_CHANGE", null, measurement, ladder, 6, 1, "REDUCE");
    // 즉시 목표 변경에 깬 run도 측정도 없으면 거절한다.
    assertThrows(
        DataAccessException.class,
        () -> insertJourneyHistory(jdbc, owner, "GOAL_CHANGE", null, null, ladder, 6, 1, "REDUCE"));
    // 다른 계정의 측정은 근거로 쓸 수 없다.
    UUID other = insertUser(jdbc);
    UUID foreign = insertMeasurement(jdbc, other, insertRun(jdbc, other));
    assertThrows(
        DataAccessException.class,
        () ->
            insertJourneyHistory(
                jdbc, owner, "GOAL_CHANGE", null, foreign, ladder, 6, 1, "REDUCE"));
  }

  @Test
  void 스테이지와_예약의_여정_열은_목록_안_종류만_받고_스테이지는_id와_종류를_함께_채운다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID measurement = insertMeasurement(jdbc, owner, insertRun(jdbc, owner));
    insertStage(jdbc, owner, measurement, UUID.randomUUID(), 1);
    UUID reservation = insertReservation(jdbc, owner, measurement);

    jdbc.update(
        "UPDATE stage_states SET journey_id = ?, journey_kind = 'EXTEND' WHERE user_id = ?",
        UUID.randomUUID(),
        owner);
    jdbc.update(
        "UPDATE ladder_reservations SET applied_journey_id = ?, journey_kind = 'HOLD' WHERE id = ?",
        UUID.randomUUID(),
        reservation);

    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("UPDATE stage_states SET journey_kind = NULL WHERE user_id = ?", owner));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update("UPDATE stage_states SET journey_kind = 'KEEP' WHERE user_id = ?", owner));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE ladder_reservations SET journey_kind = 'RECORD' WHERE id = ?",
                reservation));
  }

  @Test
  void 고정_시간_안_거리는_run당_하나이고_run을_지우면_함께_지워진다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);
    UUID kept = insertRun(jdbc, owner);
    insertFixedTimeDistance(jdbc, run, 1_800_000L, 4350.0);
    insertFixedTimeDistance(jdbc, kept, 1_800_000L, 4100.0);

    assertThrows(
        DataAccessException.class, () -> insertFixedTimeDistance(jdbc, run, 1_800_000L, 4400.0));
    assertThrows(
        DataAccessException.class,
        () -> insertFixedTimeDistance(jdbc, insertRun(jdbc, owner), 0L, 4400.0));
    assertThrows(
        DataAccessException.class,
        () -> insertFixedTimeDistance(jdbc, insertRun(jdbc, owner), 1_800_000L, -1.0));
    assertThrows(
        DataAccessException.class,
        () -> insertFixedTimeDistance(jdbc, UUID.randomUUID(), 1_800_000L, 4400.0));

    jdbc.update("DELETE FROM runs WHERE id = ?", run);

    assertEquals(
        kept,
        jdbc.queryForObject("SELECT run_id FROM run_fixed_time_distance_measurements", UUID.class));
  }

  private static void insertJourney(
      JdbcTemplate jdbc, UUID owner, String endedAt, String endReason, int stageCount) {
    jdbc.update(
        """
        INSERT INTO journeys (id, user_id, kind, axis, fixed_goal, final_goal, ladder_id, stage_count,
            start_basis, start_basis_id, started_at, ended_at, end_reason, revision, updated_at)
        VALUES (?, ?, 'HOLD', 'DURATION', %s, %s, ?, ?, 'MEASUREMENT', ?, now() - interval '10 days', %s, %s,
            0, now())
        """
            .formatted(
                GOAL,
                GOAL,
                endedAt == null ? "NULL" : endedAt,
                endReason == null ? "NULL" : endReason),
        UUID.randomUUID(),
        owner,
        UUID.randomUUID(),
        stageCount,
        UUID.randomUUID());
  }

  private static UUID insertJourneyHistory(
      JdbcTemplate jdbc,
      UUID owner,
      String reason,
      UUID referenceRun,
      UUID referenceMeasurement,
      UUID previousLadder,
      int previousLast,
      int newStart,
      String newJourneyKind) {
    UUID id = UUID.randomUUID();
    boolean profileChange = reason.equals("GOAL_CHANGE");
    jdbc.update(
        """
        INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id, reason,
            reference_run_id, selected_at, applied_at, applied_week, previous_last_stage_number,
            new_start_stage_number, new_axis, new_goal, revision, updated_at, profile_change_id,
            previous_journey_id, new_journey_id, new_journey_kind, reference_measurement_id)
        VALUES (?, ?, ?, ?, ?, ?, now(), now(), %s, ?, ?, 'DURATION', %s, 0, now(), ?, ?, ?, ?, ?)
        """
            .formatted(WEEK, GOAL),
        id,
        owner,
        previousLadder,
        UUID.randomUUID(),
        reason,
        referenceRun,
        previousLast,
        newStart,
        profileChange ? UUID.randomUUID() : null,
        UUID.randomUUID(),
        UUID.randomUUID(),
        newJourneyKind,
        referenceMeasurement);
    return id;
  }

  private static UUID insertLegacyHistory(
      JdbcTemplate jdbc,
      UUID owner,
      UUID run,
      UUID previousLadder,
      int previousLast,
      int newStart) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id, reason,
            reference_run_id, selected_at, applied_at, applied_week, previous_last_stage_number,
            new_start_stage_number, new_axis, new_goal, revision, updated_at)
        VALUES (?, ?, ?, ?, 'REASSESSMENT', ?, now(), now(), %s, ?, ?, 'DURATION', %s, 0, now())
        """
            .formatted(WEEK, GOAL),
        id,
        owner,
        previousLadder,
        UUID.randomUUID(),
        run,
        previousLast,
        newStart);
    return id;
  }

  private static void insertStage(
      JdbcTemplate jdbc, UUID owner, UUID measurement, UUID ladder, int current) {
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal,
            challenge_goal, target_pace, ladder_id, first_stage_number, first_stage_goal, assessment_id,
            weekly_completed_runs, belonging_week, revision, updated_at)
        VALUES (?, ?, now(), 'DURATION', %s, NULL, '{"minSecPerKm": 390, "maxSecPerKm": 430}', ?, 1, %s, ?,
            0, %s, 0, now())
        """
            .formatted(GOAL, GOAL, WEEK),
        owner,
        current,
        ladder,
        measurement);
  }

  private static UUID insertReservation(JdbcTemplate jdbc, UUID owner, UUID measurement) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, goal, recommended_first_goal,
            reason, recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', %s, %s, 'MEASURED', '{"minSecPerKm": 390, "maxSecPerKm": 430}',
            'INITIAL_SELECTION', 'AWAITING_SELECTION', 0, now())
        """
            .formatted(GOAL, GOAL),
        id,
        owner,
        measurement);
    return id;
  }

  private static UUID insertMeasurement(JdbcTemplate jdbc, UUID owner, UUID run) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms,
            distance_meters, end_reason, perceived_exertion, valid, measured_at, axis, goal, revision,
            updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 900000, 2200, 'USER', 3, true, now(), 'DURATION', %s, 0,
            now())
        """
            .formatted(GOAL),
        id,
        owner,
        run);
    return id;
  }

  private static void insertFixedTimeDistance(
      JdbcTemplate jdbc, UUID run, long fixedDurationMs, double distanceMeters) {
    jdbc.update(
        """
        INSERT INTO run_fixed_time_distance_measurements (run_id, fixed_duration_ms, distance_meters,
            reached_at, calculated_at, rule_version)
        VALUES (?, ?, ?, now(), now(), 'stage-2.0.0')
        """,
        run,
        fixedDurationMs,
        distanceMeters);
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
        "journey-" + id);
    jdbc.update(
        "INSERT INTO user_profiles (user_id, revision, updated_at) VALUES (?, 0, now())", id);
    return id;
  }

  private static UUID insertRun(JdbcTemplate jdbc, UUID owner) {
    UUID run = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', now(), 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', '{}', now())
        """,
        run,
        owner);
    return run;
  }
}
