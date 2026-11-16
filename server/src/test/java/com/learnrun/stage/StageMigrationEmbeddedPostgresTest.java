package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

class StageMigrationEmbeddedPostgresTest {
  @Test
  void migratesFreshDatabaseAndUpgradesV21WithoutLosingUser() {
    DataSource fresh = EmbeddedPostgresSupport.newDatabase();
    var result = EmbeddedPostgresSupport.flyway(fresh).migrate();
    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("22")));
    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("23")));
    assertStageTables(new JdbcTemplate(fresh));

    DataSource upgrade = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(upgrade, "21").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(upgrade);
    UUID owner = insertUser(jdbc);

    var upgraded = EmbeddedPostgresSupport.flyway(upgrade).migrate();

    // 뒤 spec의 migration(010 V24 등)이 더해져도 V21 다음에 22·23이 순서대로 적용되는지만 본다.
    assertEquals(
        List.of("22", "23"), upgraded.migrations.stream().map(it -> it.version).limit(2).toList());
    assertEquals(owner, jdbc.queryForObject("SELECT id FROM users", UUID.class));
    assertStageTables(jdbc);
    assertEquals(0, EmbeddedPostgresSupport.flyway(upgrade).migrate().migrationsExecuted);
  }

  @Test
  void upgradesV24AndPreservesLegacyBasisThenStoresDirectHistory() {
    DataSource dataSource = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(dataSource, "24").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(dataSource);
    Basis basis = insertBasis(jdbc);
    UUID oldLadder = insertLadder(jdbc, basis, "GOAL_CHANGE", "DURATION", 9, 38);
    UUID oldHistory = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id,
            reason, reference_run_id, goal_change_reservation_id, selected_at, applied_at, applied_week,
            previous_last_stage_number, new_start_stage_number, new_axis, new_goal, revision, updated_at)
        SELECT ?, user_id, ?, id, 'GOAL_CHANGE', basis_run_id, goal_change_reservation_id,
            created_at, applied_at, DATE '2026-10-19', 8, 9, axis, first_stage_goal, 0, updated_at
        FROM stage_ladders WHERE id = ?
        """,
        oldHistory,
        UUID.randomUUID(),
        oldLadder);
    String before =
        jdbc.queryForObject(
            "SELECT first_stage_goal::text FROM stage_ladders WHERE id = ?",
            String.class,
            oldLadder);

    var result = EmbeddedPostgresSupport.flyway(dataSource).migrate();
    // 뒤 spec의 migration(013 V26, 012 V27 등)이 더해져도 V24 다음에 25가 먼저 적용되는지만 본다.
    assertEquals(List.of("25"), result.migrations.stream().map(it -> it.version).limit(1).toList());
    assertEquals(
        before,
        jdbc.queryForObject(
            "SELECT first_stage_goal::text FROM stage_ladders WHERE id = ?",
            String.class,
            oldLadder));
    assertNull(
        jdbc.queryForObject(
            "SELECT applied_profile_goal FROM stage_ladders WHERE id = ?",
            String.class,
            oldLadder));
    assertNull(
        jdbc.queryForObject(
            "SELECT profile_change_id FROM stage_ladders WHERE id = ?", UUID.class, oldLadder));
    var repository =
        new FoundationRepository(
            jdbc, new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules());
    LadderHistory legacy = repository.load(basis.owner()).ladderHistory().get(oldHistory);
    assertEquals(basis.goalChange(), legacy.goalChangeReservationId());
    assertNull(legacy.profileChangeId());
    LadderHistory direct =
        legacy
            .withId(UUID.randomUUID())
            .withGoalChangeReservationId(null)
            .withProfileChangeId(UUID.randomUUID());
    repository.insertHistory(basis.owner(), direct, 1, direct.appliedAt());
    assertEquals(direct, repository.load(basis.owner()).ladderHistory().get(direct.id()));
    assertTrue(repository.references(basis.owner()).runKind(basis.run()) != null);
    Basis other = insertBasis(jdbc);
    assertNull(repository.references(other.owner()).runKind(basis.run()));
    assertThrows(
        DataAccessException.class,
        () ->
            repository.insertHistory(
                other.owner(), direct.withId(UUID.randomUUID()), 1, direct.appliedAt()));
    assertThrows(
        DataAccessException.class,
        () ->
            repository.insertHistory(
                basis.owner(),
                direct.withId(UUID.randomUUID()).withGoalChangeReservationId(basis.goalChange()),
                1,
                direct.appliedAt()));
    assertThrows(
        DataAccessException.class,
        () ->
            repository.insertHistory(
                basis.owner(),
                direct.withId(UUID.randomUUID()).withReferenceRunId(null),
                1,
                direct.appliedAt()));
    rejectsUpdate(
        jdbc, "ladder_replacement_history", "profile_change_id = NULL", "id", direct.id());

    jdbc.update(
        "UPDATE stage_ladders SET goal_change_reservation_id = NULL, profile_change_id = ?,"
            + " applied_profile_goal = ?::jsonb WHERE id = ?",
        direct.profileChangeId(),
        "{\"axis\":\"DURATION\",\"goal\":null,\"targetDistanceMeters\":null}",
        oldLadder);
    assertEquals(
        direct.profileChangeId(),
        jdbc.queryForObject(
            "SELECT profile_change_id FROM stage_ladders WHERE id = ?", UUID.class, oldLadder));
    for (String assignment :
        List.of(
            "goal_change_reservation_id = '" + basis.goalChange() + "'",
            "profile_change_id = NULL",
            "basis_run_id = NULL",
            "applied_profile_goal = '{}'",
            "applied_profile_goal = 'null'",
            "applied_profile_goal ="
                + " '{\"axis\":\"DISTANCE\",\"goal\":null,\"targetDistanceMeters\":null}'",
            "applied_profile_goal ="
                + " '{\"axis\":\"DURATION\",\"goal\":{\"axis\":\"DURATION\",\"durationMs\":0},\"targetDistanceMeters\":null}'")) {
      rejectsUpdate(jdbc, "stage_ladders", assignment, "id", oldLadder);
    }
  }

  @Test
  void acceptsThreeAxesAndContinuingNumbersAndCascadesAccountDeletion() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    Basis basis = insertBasis(jdbc);
    UUID first = insertLadder(jdbc, basis, "FIRST_ASSESSMENT", "DURATION", 1, 30);
    UUID replacement = insertLadder(jdbc, basis, "REASSESSMENT", "DISTANCE", 31, 60);
    UUID goalChange = insertLadder(jdbc, basis, "GOAL_CHANGE", "RECORD", 61, 61);
    jdbc.update("UPDATE stage_ladders SET basis_run_id = NULL WHERE id = ?", first);
    jdbc.update("UPDATE stage_ladders SET basis_measurement_id = NULL WHERE id = ?", goalChange);
    insertGuide(jdbc, basis.owner());
    UUID other = insertUser(jdbc);
    insertGuide(jdbc, other);
    UUID[] runs = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
    jdbc.update(
        "UPDATE weekly_run_guides SET recognized_run_ids = ?::uuid[] WHERE user_id = ?",
        runs,
        basis.owner());

    assertEquals(
        4,
        jdbc.queryForObject(
            "SELECT completed_runs FROM weekly_run_guides WHERE user_id = ?",
            Integer.class,
            basis.owner()));
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT count(*) FROM stage_ladders WHERE id IN (?, ?, ?)",
            Integer.class,
            first,
            replacement,
            goalChange));

    jdbc.update("DELETE FROM users WHERE id = ?", basis.owner());

    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM stage_ladders", Integer.class));
    assertEquals(
        List.of(other), jdbc.queryForList("SELECT user_id FROM weekly_run_guides", UUID.class));
  }

  @Test
  void enforcesLadderShapeBoundsAndOwnerReferences() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    Basis basis = insertBasis(jdbc);
    Basis other = insertBasis(jdbc);
    UUID ladder = insertLadder(jdbc, basis, "FIRST_ASSESSMENT", "DURATION", 1, 30);
    for (String assignment :
        List.of(
            "axis = 'WEIGHT'",
            "first_stage_number = 0",
            "first_stage_number = 2",
            "max_stage_number = 0",
            "max_stage_number = 31",
            "source = 'UNKNOWN'",
            "ladder_reservation_id = NULL",
            "goal_change_reservation_id = '" + basis.goalChange() + "'",
            "basis_measurement_id = NULL",
            "first_stage_goal = '{}'",
            "first_stage_goal = '{\"axis\":\"DISTANCE\",\"distanceMeters\":3000}'",
            "first_stage_goal = '{\"axis\":\"DURATION\",\"durationMs\":59999}'",
            "first_stage_goal = '{\"axis\":\"DURATION\",\"durationMs\":14400001}'",
            "first_stage_goal = '{\"axis\":\"DURATION\",\"durationMs\":null}'",
            "first_stage_goal ="
                + " '{\"axis\":\"DURATION\",\"durationMs\":1200000,\"distanceMeters\":3000}'",
            "target_distance_meters = 5000",
            "first_pace_range = '{}'",
            "first_pace_range = '{\"fastSecPerKm\":360,\"slowSecPerKm\":null}'",
            "first_pace_range = '{\"fastSecPerKm\":0,\"slowSecPerKm\":400}'",
            "first_pace_range = '{\"fastSecPerKm\":401,\"slowSecPerKm\":400}'",
            "rule_version = ''",
            "revision = -1",
            "user_id = '" + other.owner() + "'",
            "ladder_reservation_id = '" + other.reservation() + "'",
            "basis_run_id = '" + other.run() + "'",
            "basis_measurement_id = '" + other.measurement() + "'")) {
      rejectsUpdate(jdbc, "stage_ladders", assignment, "id", ladder);
    }

    UUID distance = insertLadder(jdbc, basis, "REASSESSMENT", "DISTANCE", 31, 60);
    rejectsUpdate(jdbc, "stage_ladders", "max_stage_number = 61", "id", distance);
    for (int meters : List.of(99, 42196)) {
      rejectsUpdate(
          jdbc,
          "stage_ladders",
          "first_stage_goal = '{\"axis\":\"DISTANCE\",\"distanceMeters\":" + meters + "}'",
          "id",
          distance);
    }
    UUID record = insertLadder(jdbc, basis, "GOAL_CHANGE", "RECORD", 61, 61);
    for (String assignment :
        List.of(
            "target_distance_meters = NULL",
            "target_distance_meters = 3000",
            "first_stage_goal ="
                + " '{\"axis\":\"RECORD\",\"distanceMeters\":5000,\"targetTimeMs\":999}'",
            "goal_change_reservation_id = NULL",
            "basis_run_id = NULL",
            "goal_change_reservation_id = '" + other.goalChange() + "'")) {
      rejectsUpdate(jdbc, "stage_ladders", assignment, "id", record);
    }
    for (long duration : List.of(60000L, 14400000L)) {
      jdbc.update(
          "UPDATE stage_ladders SET first_stage_goal = ?::jsonb WHERE id = ?",
          "{\"axis\":\"DURATION\",\"durationMs\":" + duration + "}",
          ladder);
    }
    for (int meters : List.of(100, 42195)) {
      jdbc.update(
          "UPDATE stage_ladders SET first_stage_goal = ?::jsonb WHERE id = ?",
          "{\"axis\":\"DISTANCE\",\"distanceMeters\":" + meters + "}",
          distance);
    }
    jdbc.update(
        """
        UPDATE stage_ladders SET first_stage_goal =
            '{"axis":"RECORD","distanceMeters":5000,"targetTimeMs":1000}',
            first_pace_range = '{"fastSecPerKm":1,"slowSecPerKm":1}' WHERE id = ?
        """,
        record);
  }

  @Test
  void enforcesWeeklyGuideKeyArrayAndCountInvariants() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    insertGuide(jdbc, owner);
    assertThrows(DataAccessException.class, () -> insertGuide(jdbc, owner));
    UUID run = UUID.randomUUID();
    for (String assignment :
        List.of(
            "week_start = DATE '2026-10-20'",
            "weekly_frequency = 0",
            "weekly_frequency = 8",
            "axis = 'WEIGHT'",
            "zone_id = ''",
            "slot_kinds = ARRAY['MAINTENANCE']",
            "slot_kinds = ARRAY['MAINTENANCE', 'UNKNOWN', 'CHALLENGE']",
            "slot_kinds = ARRAY['MAINTENANCE', NULL, 'CHALLENGE']",
            "slot_kinds = ARRAY[['MAINTENANCE', 'MAINTENANCE', 'CHALLENGE']]",
            "recognized_run_ids = NULL",
            "recognized_run_ids = ARRAY[NULL]::uuid[]",
            "recognized_run_ids = ARRAY['" + run + "', '" + run + "']::uuid[]",
            "recognized_run_ids = ARRAY[['" + run + "']]::uuid[]",
            "completed_runs = 99",
            "revision = -1")) {
      rejectsUpdate(jdbc, "weekly_run_guides", assignment, "user_id", owner);
    }
    assertEquals(
        0, jdbc.queryForObject("SELECT completed_runs FROM weekly_run_guides", Integer.class));
    assertThrows(DataAccessException.class, () -> insertGuide(jdbc, UUID.randomUUID()));
  }

  private void assertStageTables(JdbcTemplate jdbc) {
    assertEquals(
        List.of("stage_ladders", "weekly_run_guides"),
        jdbc.queryForList(
            """
            SELECT table_name FROM information_schema.tables
            WHERE table_schema = 'public' AND table_name IN ('stage_ladders', 'weekly_run_guides')
            ORDER BY table_name
            """,
            String.class));
    assertEquals(
        "_uuid",
        jdbc.queryForObject(
            """
            SELECT udt_name FROM information_schema.columns
            WHERE table_name = 'weekly_run_guides' AND column_name = 'recognized_run_ids'
            """,
            String.class));
  }

  private void rejectsUpdate(
      JdbcTemplate jdbc, String table, String assignment, String key, UUID id) {
    assertThrows(
        DataAccessException.class,
        () -> jdbc.update("UPDATE " + table + " SET " + assignment + " WHERE " + key + " = ?", id),
        assignment);
  }

  @Test
  void acceptsWeeklyFrequencyFromOneToSevenAfterV41() {
    // 002 FR-014 변경(V41): 주간 빈도를 쓰는 네 표 모두 1~7만 받는다.
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    for (int frequency : new int[] {1, 7}) {
      UUID owner = insertUser(jdbc);
      jdbc.update(
          "INSERT INTO user_profiles (user_id, weekly_frequency, updated_at) VALUES (?, ?, now())",
          owner,
          frequency);
      jdbc.update(
          """
          INSERT INTO onboarding_progress (user_id, started_at, recommended_weekly_frequency, updated_at)
          VALUES (?, now(), ?, now())
          """,
          owner,
          frequency);
      jdbc.update(
          """
          INSERT INTO weekly_run_guides (user_id, week_start, zone_id, weekly_frequency, axis,
              slot_kinds, created_at, revision, updated_at)
          VALUES (?, DATE '2026-10-19', 'Asia/Seoul', ?, 'DURATION',
              array_append(array_fill('MAINTENANCE'::text, ARRAY[? - 1]), 'CHALLENGE'), now(), 0, now())
          """,
          owner,
          frequency,
          frequency);
      jdbc.update(
          """
          INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count, state,
              zone_id, closes_at, updated_at)
          VALUES (?, DATE '2026-10-19', ?, 0, 'OPEN', 'Asia/Seoul', now(), now())
          """,
          owner,
          frequency);
    }
    for (int frequency : new int[] {0, 8}) {
      UUID owner = insertUser(jdbc);
      assertThrows(
          DataAccessException.class,
          () ->
              jdbc.update(
                  "INSERT INTO user_profiles (user_id, weekly_frequency, updated_at) VALUES (?, ?, now())",
                  owner,
                  frequency));
      assertThrows(
          DataAccessException.class,
          () ->
              jdbc.update(
                  """
                  INSERT INTO onboarding_progress (user_id, started_at, recommended_weekly_frequency,
                      updated_at)
                  VALUES (?, now(), ?, now())
                  """,
                  owner,
                  frequency));
      assertThrows(
          DataAccessException.class,
          () ->
              jdbc.update(
                  """
                  INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count,
                      state, zone_id, closes_at, updated_at)
                  VALUES (?, DATE '2026-10-19', ?, 0, 'OPEN', 'Asia/Seoul', now(), now())
                  """,
                  owner,
                  frequency));
    }
  }

  private UUID insertUser(JdbcTemplate jdbc) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "stage-" + id);
    return id;
  }

  private Basis insertBasis(JdbcTemplate jdbc) {
    UUID owner = insertUser(jdbc);
    UUID run = UUID.randomUUID();
    UUID measurement = UUID.randomUUID();
    UUID reservation = UUID.randomUUID();
    UUID goalChange = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'ASSESSMENT', 'PHONE', now(), 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', '{}', now())
        """,
        run,
        owner);
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms,
            distance_meters, end_reason, perceived_exertion, valid, measured_at, axis, revision, updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1200000, 3000, 'USER', 3, true, now(), 'DURATION', 0, now())
        """,
        measurement,
        owner,
        run);
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, recommended_first_goal,
            reason, recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', '{"axis":"DURATION","durationMs":1200000}', '측정',
            '{"fastSecPerKm":360,"slowSecPerKm":390}', 'INITIAL_SELECTION', 'AWAITING_SELECTION', 0, now())
        """,
        reservation,
        owner,
        measurement);
    jdbc.update(
        """
        INSERT INTO goal_change_reservations (id, user_id, field, previous_value, new_value,
            changed_at, effective_on, zone_id, status, revision, updated_at)
        VALUES (?, ?, 'AXIS', '"DURATION"', '"RECORD"', now(), DATE '2026-10-26', 'Asia/Seoul', 'PENDING', 0, now())
        """,
        goalChange,
        owner);
    return new Basis(owner, run, measurement, reservation, goalChange);
  }

  private UUID insertLadder(
      JdbcTemplate jdbc, Basis basis, String source, String axis, int first, int max) {
    UUID id = UUID.randomUUID();
    String goal =
        switch (axis) {
          case "DURATION" -> "{\"axis\":\"DURATION\",\"durationMs\":1200000}";
          case "DISTANCE" -> "{\"axis\":\"DISTANCE\",\"distanceMeters\":3000}";
          case "RECORD" -> "{\"axis\":\"RECORD\",\"distanceMeters\":5000,\"targetTimeMs\":1920000}";
          default -> throw new IllegalArgumentException(axis);
        };
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source,
            ladder_reservation_id, goal_change_reservation_id, basis_run_id, basis_measurement_id,
            first_stage_number, first_stage_goal, first_pace_range, max_stage_number, rule_version,
            created_at, applied_at, revision, updated_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb,
            '{"fastSecPerKm":360,"slowSecPerKm":390}', ?, 'stage-1.0.0', now(), now(), 0, now())
        """,
        id,
        basis.owner(),
        axis,
        axis.equals("RECORD") ? 5000.0 : null,
        source,
        source.equals("GOAL_CHANGE") ? null : basis.reservation(),
        source.equals("GOAL_CHANGE") ? basis.goalChange() : null,
        basis.run(),
        basis.measurement(),
        first,
        goal,
        max);
    return id;
  }

  private void insertGuide(JdbcTemplate jdbc, UUID owner) {
    jdbc.update(
        """
        INSERT INTO weekly_run_guides (user_id, week_start, zone_id, weekly_frequency, axis,
            slot_kinds, created_at, revision, updated_at)
        VALUES (?, DATE '2026-10-19', 'Asia/Seoul', 3, 'DURATION',
            ARRAY['MAINTENANCE', 'MAINTENANCE', 'CHALLENGE'], now(), 0, now())
        """,
        owner);
  }

  private record Basis(UUID owner, UUID run, UUID measurement, UUID reservation, UUID goalChange) {}
}
