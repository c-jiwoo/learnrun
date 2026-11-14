package com.learnrun.stage.ladder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.rule.StagePayloadValidator;
import com.learnrun.stage.rule.StageStore;
import com.learnrun.support.EmbeddedPostgresSupport;
import com.learnrun.support.TestObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 사다리 여정 필드(004 T142, stage-api 2.0.0). stage-1.x 사다리는 여정 필드 null, intermediateGoal false로 돌려준다.
 */
class StageLadderJourneyFieldsTest {
  private static final Instant AT = Instant.parse("2026-11-02T03:00:00Z");
  private static final PaceRange PACE = new PaceRange(360, 390);
  private static final Goal LEGACY_GOAL =
      new Goal(Axis.DURATION, 1_800_000L, null, null, null, null);
  private static final List<String> JOURNEY_FIELDS =
      List.of(
          "journeyId",
          "journeyIndex",
          "kind",
          "fixedDurationMs",
          "finalTargetDistanceMeters",
          "finalTargetRecordMs",
          "journeyGoal",
          "previousLadderId",
          "startVdot",
          "firstGap");

  private final JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
  private final StageStore store = new StageStore(jdbc, TestObjectMapper.instance);

  @Test
  void 기존_stage_1_x_행은_여정_필드_null과_intermediateGoal_false로_읽는다() {
    Basis basis = insertBasis();
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, target_distance_meters, source,
            ladder_reservation_id, basis_run_id, basis_measurement_id, first_stage_number,
            first_stage_goal, first_pace_range, max_stage_number, rule_version, created_at,
            applied_at, revision, updated_at)
        VALUES (?, ?, 'DURATION', NULL, 'FIRST_ASSESSMENT', ?, ?, ?, 1,
            '{"axis": "DURATION", "durationMs": 1800000}', '{"fastSecPerKm": 360, "slowSecPerKm": 390}',
            30, 'stage-1.0.0', now(), now(), 3, now())
        """,
        id,
        basis.owner(),
        basis.reservation(),
        basis.run(),
        basis.measurement());

    StageLadder ladder = store.ladder(basis.owner(), id);

    assertNull(ladder.value().journeyId());
    assertNull(ladder.value().kind());
    assertNull(ladder.value().journeyGoal());
    assertFalse(ladder.value().intermediateGoal());
    JsonNode json = TestObjectMapper.instance.valueToTree(ladder);
    for (String field : JOURNEY_FIELDS) {
      assertTrue(json.has(field), field);
      assertTrue(json.get(field).isNull(), field);
    }
    assertFalse(json.get("intermediateGoal").asBoolean(true));
    assertEquals(3, json.get("revision").asInt());
  }

  @Test
  void stage_1_x_사다리를_저장해도_다시_읽은_값이_같아_같은_요청이_중복으로_처리된다() {
    Basis basis = insertBasis();
    StageLadderCreate legacy = legacy(basis);

    store.insert(basis.owner(), legacy, AT);

    assertEquals(legacy, store.ladder(basis.owner(), legacy.id()).value());
    assertNull(
        jdbc.queryForObject(
            "SELECT intermediate_goal FROM stage_ladders WHERE id = ?",
            Boolean.class,
            legacy.id()));
  }

  @Test
  void 여정_필드를_저장하고_그대로_돌려준다() {
    Basis basis = insertBasis();
    StageLadderCreate first = firstJourney(basis);
    StageLadderCreate next = nextJourney(basis, first.id());

    store.insert(basis.owner(), first, AT);
    store.insert(basis.owner(), next, AT.plusSeconds(1));

    List<StageLadder> ladders = store.ladders(basis.owner());
    assertEquals(List.of(first, next), ladders.stream().map(StageLadder::value).toList());
    JsonNode json = TestObjectMapper.instance.valueToTree(ladders.get(1));
    assertEquals("REDUCE", json.get("kind").asText());
    assertEquals("NEXT_JOURNEY", json.get("source").asText());
    assertEquals(2, json.get("journeyIndex").asInt());
    assertEquals(first.id().toString(), json.get("previousLadderId").asText());
    assertTrue(json.get("intermediateGoal").asBoolean());
  }

  @Test
  void 요청은_여정_필드를_빠뜨리면_받지_않는다() throws Exception {
    Basis basis = insertBasis();
    ObjectNode body = TestObjectMapper.instance.valueToTree(firstJourney(basis));
    TestObjectMapper.instance.treeToValue(body, StageLadderCreate.class);

    for (String field :
        List.of("journeyId", "kind", "journeyGoal", "intermediateGoal", "firstGap")) {
      ObjectNode missing = body.deepCopy();
      missing.remove(field);
      assertThrows(
          Exception.class,
          () -> TestObjectMapper.instance.treeToValue(missing, StageLadderCreate.class),
          field);
    }
  }

  @Test
  void stage_1_x_사다리는_여정_값을_가질_수_없고_여정은_머리_값이_있어야_한다() {
    Basis basis = insertBasis();
    StageLadderCreate legacy = legacy(basis);
    StageLadderCreate journey = firstJourney(basis);

    StagePayloadValidator.ladder(legacy);
    StagePayloadValidator.ladder(journey);
    for (StageLadderCreate invalid :
        List.of(
            legacy.withKind(JourneyKind.EXTEND),
            legacy.withIntermediateGoal(true),
            legacy.withFirstGap(0.0),
            legacy.withSource(StageLadderCreate.Source.LEGACY_RESET),
            journey.withJourneyIndex(null),
            journey.withJourneyIndex(0),
            journey.withKind(null),
            journey.withJourneyGoal(null),
            journey.withJourneyGoal(LEGACY_GOAL.withAxis(Axis.DISTANCE)),
            journey.withFirstGap(null),
            journey.withFirstGap(-0.1),
            journey.withStartVdot(Double.NaN))) {
      assertThrows(
          ValidationException.class,
          () -> StagePayloadValidator.ladder(invalid),
          invalid::toString);
    }
  }

  private static StageLadderCreate legacy(Basis basis) {
    return new StageLadderCreate(
        UUID.randomUUID(),
        null,
        null,
        Axis.DURATION,
        null,
        null,
        null,
        null,
        null,
        null,
        false,
        StageLadderCreate.Source.FIRST_ASSESSMENT,
        null,
        basis.reservation(),
        null,
        null,
        null,
        basis.run(),
        basis.measurement(),
        1,
        LEGACY_GOAL,
        null,
        null,
        PACE,
        30,
        "stage-1.0.0",
        AT,
        AT);
  }

  /** 3km/20분 측정으로 만든 30분 늘리기 첫 여정(research §13 예시). */
  private static StageLadderCreate firstJourney(Basis basis) {
    return new StageLadderCreate(
        UUID.randomUUID(),
        UUID.randomUUID(),
        1,
        Axis.DURATION,
        JourneyKind.EXTEND,
        1_800_000L,
        null,
        5000.0,
        null,
        new Goal(Axis.DURATION, 1_800_000L, 5000.0, null, null, null),
        false,
        StageLadderCreate.Source.FIRST_ASSESSMENT,
        null,
        basis.reservation(),
        null,
        null,
        null,
        basis.run(),
        basis.measurement(),
        1,
        new Goal(Axis.DURATION, 1_800_000L, 3970.0, null, null, null),
        22.95,
        0.53,
        PACE,
        17,
        "stage-2.0.0",
        AT,
        AT);
  }

  /** 첫 여정을 끝내고 사용자가 고른 중간 목표로 넘어간 5km 줄이기 여정. */
  private static StageLadderCreate nextJourney(Basis basis, UUID previous) {
    return new StageLadderCreate(
        UUID.randomUUID(),
        UUID.randomUUID(),
        2,
        Axis.DISTANCE,
        JourneyKind.REDUCE,
        null,
        5000.0,
        null,
        1_500_000L,
        new Goal(Axis.DISTANCE, null, 5000.0, 1_680_000L, null, null),
        true,
        StageLadderCreate.Source.NEXT_JOURNEY,
        previous,
        null,
        null,
        UUID.randomUUID(),
        new StageLadderCreate.AppliedProfileGoal(
            Axis.DISTANCE, new Goal(Axis.DISTANCE, null, 5000.0, 1_500_000L, null, null), null),
        basis.run(),
        null,
        1,
        new Goal(Axis.DISTANCE, null, 5000.0, 2_100_000L, null, null),
        28.1,
        0.4,
        PACE,
        30,
        "stage-2.0.0",
        AT.plusSeconds(1),
        AT.plusSeconds(1));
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
        "ladder-fields-" + owner);
    jdbc.update(
        "INSERT INTO user_profiles (user_id, revision, updated_at) VALUES (?, 0, now())", owner);
    UUID run = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', now(), 'Asia/Seoul', DATE '2026-11-02',
            DATE '2026-11-02', '{}', now())
        """,
        run,
        owner);
    UUID measurement = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms,
            distance_meters, end_reason, perceived_exertion, valid, measured_at, axis, goal, revision,
            updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 1200000, 3000, 'USER', 3, true, now(), 'DURATION',
            '{"axis": "DURATION", "durationMs": 1800000}', 0, now())
        """,
        measurement,
        owner,
        run);
    UUID reservation = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, goal, recommended_first_goal,
            reason, recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', '{"axis": "DURATION", "durationMs": 1800000}',
            '{"axis": "DURATION", "durationMs": 1800000}', 'MEASURED',
            '{"fastSecPerKm": 360, "slowSecPerKm": 390}', 'INITIAL_SELECTION', 'AWAITING_SELECTION', 0,
            now())
        """,
        reservation,
        owner,
        measurement);
    return new Basis(owner, run, measurement, reservation);
  }

  private record Basis(UUID owner, UUID run, UUID measurement, UUID reservation) {}
}
