package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V46 stage-2.0.0 여정 열(004 T140, data-model 1절). V45 DB에서 올려도 기존 stage-1.x 사다리는 새 열이 null로 남고, 여정
 * 행만 여정 제약을 따른다.
 */
class StageLadderJourneyMigrationTest {
  private static final String WEEK = "DATE '2026-10-19'";
  private static final String GOAL = "'{\"axis\": \"DURATION\", \"durationMs\": 1800000}'";
  private static final String PACE = "'{\"fastSecPerKm\": 360, \"slowSecPerKm\": 390}'";
  private static final List<String> JOURNEY_COLUMNS =
      List.of(
          "journey_id",
          "journey_index",
          "kind",
          "fixed_duration_ms",
          "final_target_distance_meters",
          "final_target_record_ms",
          "journey_goal",
          "intermediate_goal",
          "previous_ladder_id",
          "start_vdot",
          "first_gap");

  @Test
  void V45에서_올리면_기존_사다리는_여정_열이_null이고_값은_그대로다() {
    DataSource dataSource = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(dataSource, "45").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    Basis basis = insertBasis(jdbc);
    UUID legacy = insertLegacyLadder(jdbc, basis);
    Map<String, Object> before =
        jdbc.queryForMap(
            "SELECT axis, source, first_stage_number, first_stage_goal::text AS goal,"
                + " max_stage_number, rule_version FROM stage_ladders WHERE id = ?",
            legacy);

    var result = EmbeddedPostgresSupport.flyway(dataSource).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("46")));
    assertEquals(
        before,
        jdbc.queryForMap(
            "SELECT axis, source, first_stage_number, first_stage_goal::text AS goal,"
                + " max_stage_number, rule_version FROM stage_ladders WHERE id = ?",
            legacy));
    Map<String, Object> journey =
        jdbc.queryForMap(
            "SELECT " + String.join(", ", JOURNEY_COLUMNS) + " FROM stage_ladders WHERE id = ?",
            legacy);
    for (String column : JOURNEY_COLUMNS) assertEquals(null, journey.get(column), column);
  }

  @Test
  void stage_1_x_사다리에는_여정_열이나_새_근거를_채울_수_없다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    Basis basis = insertBasis(jdbc);
    UUID legacy = insertLegacyLadder(jdbc, basis);

    for (String assignment :
        List.of(
            "kind = 'HOLD'",
            "journey_index = 1",
            "start_vdot = 30",
            "first_gap = 0.5",
            "intermediate_goal = false",
            "source = 'NEXT_JOURNEY', profile_change_id = '"
                + UUID.randomUUID()
                + "',"
                + " ladder_reservation_id = NULL",
            "source = 'LEGACY_RESET', ladder_reservation_id = NULL")) {
      rejectsUpdate(jdbc, assignment, legacy);
    }
  }

  @Test
  void 첫_측정_다음_목표_기존_계정_처리_여정을_저장한다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    Basis basis = insertBasis(jdbc);
    UUID first = insertFirstJourney(jdbc, basis);
    UUID next = insertNextJourney(jdbc, basis, first);
    UUID reset = insertLegacyReset(jdbc, insertBasis(jdbc));

    Map<String, Object> saved =
        jdbc.queryForMap(
            "SELECT source, kind, journey_index, previous_ladder_id, target_distance_meters,"
                + " final_target_record_ms, start_vdot FROM stage_ladders WHERE id = ?",
            next);
    assertEquals("NEXT_JOURNEY", saved.get("source"));
    assertEquals("REDUCE", saved.get("kind"));
    assertEquals(2, saved.get("journey_index"));
    assertEquals(first, saved.get("previous_ladder_id"));
    assertEquals(5000.0, saved.get("target_distance_meters"));
    assertEquals(1_800_000L, saved.get("final_target_record_ms"));
    assertEquals(
        "LEGACY_RESET",
        jdbc.queryForObject("SELECT source FROM stage_ladders WHERE id = ?", String.class, reset));
  }

  @Test
  void 여정_행은_종류_축_조합과_고정값_칸_번호_규칙을_지킨다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    Basis basis = insertBasis(jdbc);
    UUID first = insertFirstJourney(jdbc, basis);
    UUID next = insertNextJourney(jdbc, basis, first);

    for (String assignment :
        List.of(
            // 늘리기는 시간 고정에서만
            "kind = 'REDUCE'",
            "axis = 'RECORD'",
            "first_stage_number = 2, max_stage_number = 18",
            "journey_index = 2",
            "journey_id = NULL",
            "intermediate_goal = NULL",
            "fixed_duration_ms = NULL",
            "fixed_duration_ms = 59999",
            // 고정 시간 상한은 240분이다(V57)
            "fixed_duration_ms = 14400001",
            "journey_goal = '{\"axis\": \"DURATION\", \"durationMs\": 14400001,"
                + " \"distanceMeters\": 5000}'",
            "final_target_record_ms = 1800000",
            "target_distance_meters = 5000",
            // 늘리기·줄이기는 시작 VDOT가 있고 칸은 1.0 이하
            "start_vdot = NULL",
            "first_gap = 1.01",
            "first_gap = 0",
            "max_stage_number = 31",
            "journey_goal = '{\"axis\": \"DURATION\", \"durationMs\": 1800000}'",
            "journey_goal = '{\"axis\": \"DISTANCE\", \"distanceMeters\": 5000}'",
            "first_stage_goal = '{\"axis\": \"DURATION\", \"durationMs\": 1800000,"
                + " \"distanceMeters\": 3970, \"targetTimeMs\": 1}'",
            "previous_ladder_id = id")) {
      rejectsUpdate(jdbc, assignment, first);
    }
    // 240분 고정은 받는다.
    jdbc.update(
        """
        UPDATE stage_ladders SET fixed_duration_ms = 14400000,
            first_stage_goal = '{"axis": "DURATION", "durationMs": 14400000, "distanceMeters": 3970}',
            journey_goal = '{"axis": "DURATION", "durationMs": 14400000, "distanceMeters": 5000}'
        WHERE id = ?
        """,
        first);
    for (String assignment :
        List.of(
            // 다음 여정은 직전 여정이 있어야 하고 첫 여정 번호를 쓸 수 없다
            "previous_ladder_id = NULL",
            "journey_index = 1",
            "kind = 'EXTEND'",
            "target_distance_meters = NULL",
            "target_distance_meters = 42196",
            "fixed_duration_ms = 1800000",
            "final_target_distance_meters = 6000",
            "profile_change_id = NULL",
            "basis_run_id = NULL, basis_measurement_id = NULL",
            "first_stage_goal = '{\"axis\": \"DISTANCE\", \"distanceMeters\": 5000}'")) {
      rejectsUpdate(jdbc, assignment, next);
    }
    // 버티기는 VDOT 없이 비율 칸(0.10 이하)만 쓴다.
    jdbc.update(
        """
        UPDATE stage_ladders SET kind = 'HOLD', start_vdot = NULL, first_gap = 0.1,
            first_stage_goal = '{"axis": "DISTANCE", "distanceMeters": 2700}',
            journey_goal = '{"axis": "DISTANCE", "distanceMeters": 5000}'
        WHERE id = ?
        """,
        next);
    rejectsUpdate(jdbc, "first_gap = 0.11", next);
    rejectsUpdate(jdbc, "start_vdot = 30", next);
  }

  @Test
  void 여정과_사다리는_1대1이고_직전_여정은_같은_계정의_사다리다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    Basis basis = insertBasis(jdbc);
    UUID first = insertFirstJourney(jdbc, basis);
    UUID next = insertNextJourney(jdbc, basis, first);
    Basis other = insertBasis(jdbc);
    UUID foreign = insertFirstJourney(jdbc, other);

    rejectsUpdate(
        jdbc,
        "journey_id = (SELECT journey_id FROM stage_ladders WHERE id = '" + first + "')",
        next);
    rejectsUpdate(jdbc, "previous_ladder_id = '" + foreign + "'", next);
    // 직전 여정을 가리키는 사다리가 있으면 지울 수 없다.
    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("DELETE FROM stage_ladders WHERE id = ?", first));
  }

  @Test
  void 적용_프로필_목표는_여정_행에서_1_6_0_Goal_모양을_받는다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    Basis basis = insertBasis(jdbc);
    UUID next = insertNextJourney(jdbc, basis, insertFirstJourney(jdbc, basis));

    jdbc.update(
        """
        UPDATE stage_ladders SET applied_profile_goal = '{"axis": "DISTANCE", "goal": {"axis": "DISTANCE",
            "distanceMeters": 5000, "targetTimeMs": 1800000}, "targetDistanceMeters": null}'
        WHERE id = ?
        """,
        next);
    rejectsUpdate(
        jdbc,
        "applied_profile_goal = '{\"axis\": \"DURATION\", \"goal\": null, \"targetDistanceMeters\":"
            + " null}'",
        next);
    rejectsUpdate(
        jdbc,
        "applied_profile_goal = '{\"axis\": \"DISTANCE\", \"goal\": {\"axis\": \"DISTANCE\","
            + " \"distanceMeters\": 5000, \"durationMs\": 1}, \"targetDistanceMeters\": null}'",
        next);
  }

  private static void rejectsUpdate(JdbcTemplate jdbc, String assignment, UUID id) {
    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("UPDATE stage_ladders SET " + assignment + " WHERE id = ?", id),
        assignment);
  }

  private static UUID insertLegacyLadder(JdbcTemplate jdbc, Basis basis) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source,
            ladder_reservation_id, basis_run_id, basis_measurement_id, first_stage_number,
            first_stage_goal, first_pace_range, max_stage_number, rule_version, created_at,
            applied_at, revision, updated_at)
        VALUES (?, ?, 'DURATION', NULL, 'FIRST_ASSESSMENT', ?, ?, ?, 1, %s::jsonb, %s::jsonb, 30,
            'stage-1.0.0', now(), now(), 0, now())
        """
            .formatted(GOAL, PACE),
        id,
        basis.owner(),
        basis.reservation(),
        basis.run(),
        basis.measurement());
    return id;
  }

  /** 3km/20분 측정으로 만든 30분 늘리기 첫 여정(research §13 예시). */
  private static UUID insertFirstJourney(JdbcTemplate jdbc, Basis basis) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source,
            ladder_reservation_id, basis_run_id, basis_measurement_id, first_stage_number,
            first_stage_goal, first_pace_range, max_stage_number, rule_version, created_at,
            applied_at, revision, updated_at, journey_id, journey_index, kind, fixed_duration_ms,
            final_target_distance_meters, final_target_record_ms, journey_goal, intermediate_goal,
            previous_ladder_id, start_vdot, first_gap)
        VALUES (?, ?, 'DURATION', NULL, 'FIRST_ASSESSMENT', ?, ?, ?, 1,
            '{"axis": "DURATION", "durationMs": 1800000, "distanceMeters": 3970}', %s::jsonb, 17,
            'stage-2.0.0', now(), now(), 0, now(), ?, 1, 'EXTEND', 1800000, 5000, NULL,
            '{"axis": "DURATION", "durationMs": 1800000, "distanceMeters": 5000}', false, NULL,
            22.95, 0.53)
        """
            .formatted(PACE),
        id,
        basis.owner(),
        basis.reservation(),
        basis.run(),
        basis.measurement(),
        UUID.randomUUID());
    return id;
  }

  /** 첫 여정을 끝내고 5km 거리 고정 줄이기로 넘어간 두 번째 여정. */
  private static UUID insertNextJourney(JdbcTemplate jdbc, Basis basis, UUID previous) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source,
            profile_change_id, basis_run_id, first_stage_number, first_stage_goal, first_pace_range,
            max_stage_number, rule_version, created_at, applied_at, revision, updated_at, journey_id,
            journey_index, kind, fixed_duration_ms, final_target_distance_meters,
            final_target_record_ms, journey_goal, intermediate_goal, previous_ladder_id, start_vdot,
            first_gap)
        VALUES (?, ?, 'DISTANCE', 5000, 'NEXT_JOURNEY', ?, ?, 1,
            '{"axis": "DISTANCE", "distanceMeters": 5000, "targetTimeMs": 2100000}', %s::jsonb, 12,
            'stage-2.0.0', now(), now(), 0, now(), ?, 2, 'REDUCE', NULL, NULL, 1800000,
            '{"axis": "DISTANCE", "distanceMeters": 5000, "targetTimeMs": 1800000}', false, ?,
            28.1, 0.4)
        """
            .formatted(PACE),
        id,
        basis.owner(),
        UUID.randomUUID(),
        basis.run(),
        UUID.randomUUID(),
        previous);
    return id;
  }

  /** 기존 계정 처리(research §15). 마지막 적용 측정으로 만든 시간 고정 버티기 첫 여정이다. */
  private static UUID insertLegacyReset(JdbcTemplate jdbc, Basis basis) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source,
            basis_measurement_id, first_stage_number, first_stage_goal, first_pace_range,
            max_stage_number, rule_version, created_at, applied_at, revision, updated_at, journey_id,
            journey_index, kind, fixed_duration_ms, journey_goal, intermediate_goal, start_vdot,
            first_gap)
        VALUES (?, ?, 'DURATION', NULL, 'LEGACY_RESET', ?, 1,
            '{"axis": "DURATION", "durationMs": 162000}', %s::jsonb, 30, 'stage-2.0.0', now(), now(),
            0, now(), ?, 1, 'HOLD', 1800000, '{"axis": "DURATION", "durationMs": 1800000}', false,
            NULL, 0.069)
        """
            .formatted(PACE),
        id,
        basis.owner(),
        basis.measurement(),
        UUID.randomUUID());
    return id;
  }

  private static Basis insertBasis(JdbcTemplate jdbc) {
    UUID owner = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        owner,
        "ladder-journey-" + owner);
    jdbc.update(
        "INSERT INTO user_profiles (user_id, revision, updated_at) VALUES (?, 0, now())", owner);
    UUID run = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', now(), 'Asia/Seoul', %s, %s, '{}', now())
        """
            .formatted(WEEK, WEEK),
        run,
        owner);
    UUID measurement = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms,
            distance_meters, end_reason, perceived_exertion, valid, measured_at, axis, goal, revision,
            updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1200000, 3000, 'USER', 3, true, now(), 'DURATION',
            %s, 0, now())
        """
            .formatted(GOAL),
        measurement,
        owner,
        run);
    UUID reservation = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, goal, recommended_first_goal,
            reason, recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', %s, %s, 'MEASURED', %s, 'INITIAL_SELECTION',
            'AWAITING_SELECTION', 0, now())
        """
            .formatted(GOAL, GOAL, PACE),
        reservation,
        owner,
        measurement);
    return new Basis(owner, run, measurement, reservation);
  }

  private record Basis(UUID owner, UUID run, UUID measurement, UUID reservation) {}
}
