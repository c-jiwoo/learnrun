package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.rule.Vdot;
import com.learnrun.support.EmbeddedPostgresSupport;
import com.learnrun.support.TestObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * T126: 첫 측정 배치 근거(018 US8, FR-044, research R25)를 실제 스키마에서 읽는다. 유효한 첫 측정을 근거로 만든 첫 여정 사다리가 있을 때만
 * 값이 있고, 1단계 목표·범위·VDOT는 사다리 값을 그대로 쓴다. worker의 대기 조건도 같은 조인({@link PlacementReader#LADDER_JOIN})을
 * 쓴다.
 */
class PlacementReaderTest {
  private static final String WEEK = "DATE '2026-10-19'";
  private static final String GOAL = "'{\"axis\": \"DURATION\", \"durationMs\": 1800000}'";
  private static final String PACE = "'{\"fastSecPerKm\": 438.4, \"slowSecPerKm\": 468.4}'";

  private final JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
  private final PlacementReader reader = new PlacementReader(jdbc, TestObjectMapper.instance);

  @Test
  void 첫_여정이_없으면_null이고_만들어지면_사다리_값으로_근거를_낸다() {
    Basis basis = insertBasis();
    assertNull(reader.read(basis.run()));

    insertFirstJourney(basis);
    FeedbackInput.Placement placement = reader.read(basis.run());

    assertNotNull(placement);
    assertEquals(JourneyKind.EXTEND, placement.journeyKind());
    assertEquals(Axis.DURATION, placement.axis());
    assertEquals(1_800_000L, placement.fixedDurationMs());
    assertNull(placement.fixedDistanceMeters());
    assertEquals(1_200_000L, placement.measuredSustainedMs());
    assertEquals(3_000.0, placement.measuredDistanceMeters());
    // 갈 수 있는 거리는 측정(3km/20분) VDOT으로 구한다. 사다리의 start_vdot(1단계 3.97km의 VDOT)을 쓰면 1단계 거리와 같아진다.
    assertEquals(
        Vdot.distanceFor(Vdot.of(3_000, 1_200_000), 1_800_000),
        placement.reachableDistanceMeters());
    assertTrue(placement.reachableDistanceMeters() > 4_300);
    assertNull(placement.reachableTimeMs());
    assertEquals(0.9, placement.marginRatio());
    assertEquals(3_970.0, placement.stage1DistanceMeters());
    assertEquals(1_800_000L, placement.stage1DurationMs());
    assertEquals(438.4, placement.stage1PaceFastSecPerKm());
    assertEquals(468.4, placement.stage1PaceSlowSecPerKm());
    assertNull(placement.walkingPaceSecPerKm());
  }

  @Test
  void 재측정이면_null이다() {
    Basis reassessed = insertBasis();
    insertFirstJourney(reassessed);
    jdbc.update(
        "UPDATE measurement_results SET type = 'REASSESSMENT' WHERE id = ?",
        reassessed.measurement());
    assertNull(reader.read(reassessed.run()));
  }

  /** 3km/20분 측정으로 만든 30분 늘리기 첫 여정(004 research §13 예시, 1단계 3.97km). */
  private void insertFirstJourney(Basis basis) {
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
            20.43, 0.53)
        """
            .formatted(PACE),
        UUID.randomUUID(),
        basis.owner(),
        basis.reservation(),
        basis.run(),
        basis.measurement(),
        UUID.randomUUID());
  }

  private Basis insertBasis() {
    UUID owner = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        owner,
        "placement-" + owner);
    jdbc.update(
        "INSERT INTO user_profiles (user_id, revision, updated_at) VALUES (?, 0, now())", owner);
    UUID run = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'ASSESSMENT', 'PHONE', now(), 'Asia/Seoul', %s, %s, '{}', now())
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
