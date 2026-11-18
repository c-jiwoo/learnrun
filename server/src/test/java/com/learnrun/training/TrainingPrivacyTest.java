package com.learnrun.training;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;

class TrainingPrivacyTest extends TrainingTestSupport {
  @Test
  void TR_FIELDS_explicitWhitelistKeepsOnlyRequiredManagementDatesAndNoSourceDates() {
    var account = createAccount();
    var consent = consent(account);
    var id = run(account, start().withTrainingConsentId(consent).withMode(RunMode.PHONE_WATCH));
    // Source fixture에는 좌표·원문·날짜가 들어 있다.
    sync(
        account,
        id,
        "tracking",
        postEffectiveFixture(TrainingRecordMapperTest.richTracking(), Tracking.class),
        0);
    sync(account, id, "report", report(), 0);
    collector.run();
    var row = record(id);
    var columns =
        jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'training' AND"
                + " table_name = 'training_records'",
            String.class);
    assertEquals(
        Set.of(
            "source_ref_key",
            "pseudonym_key",
            "consent_text_version",
            "consent_agreed_at",
            "sequence_index",
            "day_of_week",
            "start_hour_local",
            "days_since_previous",
            "start_conditions",
            "outcome",
            "signals",
            "recommendation",
            "environment",
            "next_run",
            "supplemented_at",
            "created_at",
            "updated_at",
            "expires_at"),
        Set.copyOf(columns));
    keys(
        row.path("start_conditions"),
        "kind",
        "axis",
        "journeyKind",
        "journeyRefKey",
        "currentStage",
        "selectedStage",
        "challengeStage",
        "goal",
        "targetPace",
        "checkIn");
    keys(row.path("start_conditions").path("checkIn"), "pain", "painAreas", "fatigue");
    keys(row.path("start_conditions").path("goal"), "axis", "distanceMeters", "targetTimeMs");
    keys(row.path("start_conditions").path("targetPace"), "fastSecPerKm", "slowSecPerKm");
    keys(
        row.path("outcome"),
        "inRangeTimeRatio",
        "passed",
        "judgementStatus",
        "promotionApplied",
        "perceivedExertion",
        "distanceMeters",
        "movingMs",
        "splitPaces",
        "gapSplitPaces",
        "cadence",
        "heartRate",
        "fixedTimeDistance",
        "maxContinuousDistanceMeters");
    keys(row.path("signals"), "fatigue", "voice", "fatigueEvaluation");
    keys(row.path("signals").path("fatigue").get(0), "kind", "causes", "evidence", "spoken");
    keys(row.path("signals").path("voice").get(0), "phraseKey", "triggerKind");
    keys(
        row.path("signals").path("fatigueEvaluation"),
        "evaluated",
        "notEvaluatedReason",
        "cadenceAvailable",
        "gapAvailable",
        "hrLimitBpm",
        "hrLimitSource",
        "decouplingPct",
        "driftDetected",
        "overloadTotalMs");
    keys(row.path("environment"), "weather");
    keys(row.path("environment").path("weather").get(0), "windSpeedMps", "windDirectionDegrees");
    keys(row.path("recommendation"), "kind", "userChoice", "levelGuidance");
    keys(row.path("outcome").path("cadence"), "avg", "early", "late");
    keys(row.path("outcome").path("heartRate"), "avg", "max", "drift");
    row.path("outcome").path("splitPaces").forEach(split -> keys(split, "index", "paceSecPerKm"));
    row.path("outcome")
        .path("gapSplitPaces")
        .forEach(split -> keys(split, "index", "paceSecPerKm"));
    for (String field :
        new String[] {
          "start_conditions", "outcome", "signals", "recommendation", "environment", "next_run"
        }) {
      String json = row.get(field).toString();
      assertFalse(json.contains(account.userId().toString()));
      assertFalse(json.contains(id.toString()));
      assertFalse(json.contains(start().ladderId().toString()));
      assertFalse(json.contains("2026-"));
      assertFalse(json.contains("37.5665"));
      assertFalse(json.contains("원문은"));
    }
    // FR039의 동의·생성·보충·만료 관리 시각은 금지한 원본 달리기 시각과 구분한다.
    assertFalse(row.path("consent_agreed_at").isNull());
    assertFalse(row.path("created_at").isNull());
    assertFalse(row.path("supplemented_at").path("tracking").isNull());
  }

  @Test
  void TR_FIELDS_contract160JourneyRunKeepsKindButNeverRawJourneyId() {
    var account = createAccount();
    var consent = consent(account);
    UUID journeyId = UUID.randomUUID();
    var start =
        journeyStart(STARTED_AT, JourneyKind.EXTEND, Axis.DURATION, journeyId)
            .withTrainingConsentId(consent);
    var id = run(account, start);
    sync(
        account,
        id,
        "report",
        report()
            .withTargetDistanceMeasurement(null)
            .withFixedTimeDistanceMeasurement(
                postEffectiveFixture(
                    RunSamples.fixedTimeDistance(), FixedTimeDistanceMeasurement.class))
            .withRecommendation(
                new Recommendation(
                    RecommendationKind.CHALLENGE,
                    null,
                    "ACKNOWLEDGED",
                    NOW,
                    new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 4))),
        0);
    collector.run();
    var row = record(id);
    assertEquals("EXTEND", row.path("start_conditions").path("journeyKind").asText());
    keys(row.path("outcome").path("fixedTimeDistance"), "fixedDurationMs", "distanceMeters");
    keys(row.path("recommendation").path("levelGuidance"), "kind", "stageNumber");
    for (String field :
        new String[] {
          "start_conditions", "outcome", "signals", "recommendation", "environment", "next_run"
        }) {
      String json = row.get(field).toString();
      // 원본 여정 식별자는 원본 사다리 식별자처럼 금지 항목이다.
      assertFalse(json.contains(journeyId.toString()), field);
      assertFalse(json.contains("journeyId"), field);
      assertFalse(json.contains(start.ladderId().toString()), field);
      assertFalse(json.contains("2026-"), field);
    }
  }

  @Test
  void TR_FIELDS_journeyRefKeyIsRandomPerJourneyAndOnlyMappedInPrivateLinkTable() {
    var account = createAccount();
    var consent = consent(account);
    UUID journeyA = UUID.randomUUID();
    UUID journeyB = UUID.randomUUID();
    UUID first =
        run(
            account,
            journeyStart(STARTED_AT, JourneyKind.REDUCE, Axis.DISTANCE, journeyA)
                .withTrainingConsentId(consent));
    UUID second =
        run(
            account,
            journeyStart(STARTED_AT.plusSeconds(86400), JourneyKind.REDUCE, Axis.DISTANCE, journeyA)
                .withTrainingConsentId(consent));
    UUID other =
        run(
            account,
            journeyStart(STARTED_AT.plusSeconds(172800), JourneyKind.HOLD, Axis.DURATION, journeyB)
                .withTrainingConsentId(consent));
    UUID legacy =
        run(account, start(STARTED_AT.plusSeconds(259200)).withTrainingConsentId(consent));
    collector.run();
    String keyA = record(first).path("start_conditions").path("journeyRefKey").asText();
    String keyB = record(other).path("start_conditions").path("journeyRefKey").asText();
    UUID.fromString(keyA);
    assertEquals(keyA, record(second).path("start_conditions").path("journeyRefKey").asText());
    assertNotEquals(keyA, keyB);
    assertTrue(record(legacy).path("start_conditions").path("journeyRefKey").isNull());
    // 앞 기록의 nextRun도 실제 다음 러닝의 여정 구분 키를 쓴다.
    assertEquals(keyA, record(first).path("next_run").path("journeyRefKey").asText());
    assertEquals(keyB, record(second).path("next_run").path("journeyRefKey").asText());
    assertTrue(record(other).path("next_run").path("journeyRefKey").isNull());
    // 키는 원본 journeyId와 계산 관계가 없고, 대응은 training_link에만 있다.
    String all =
        jdbc.queryForObject(
            "SELECT string_agg(row_to_json(t)::text, '') FROM training.training_records t",
            String.class);
    for (UUID journeyId : new UUID[] {journeyA, journeyB}) {
      String key =
          jdbc.queryForObject(
              "SELECT journey_ref_key::text FROM training_link.pseudonym_journey_links"
                  + " WHERE journey_id = ?",
              String.class,
              journeyId);
      assertEquals(journeyId.equals(journeyA) ? keyA : keyB, key);
      assertNotEquals(journeyId.toString(), key);
      assertNotEquals(UUID.nameUUIDFromBytes(journeyId.toString().getBytes()).toString(), key);
      assertFalse(all.contains(journeyId.toString()));
    }
    assertEquals(2, count("training_link.pseudonym_journey_links"));
  }

  @Test
  void TR_FIELDS_pipelineRoleCanOnlyReadTrainingAndApiRoleCanManageBothSchemas() {
    tx().executeWithoutResult(
            status -> {
              jdbc.execute("SET LOCAL ROLE learnrun_training_pipeline");
              jdbc.queryForList("SELECT * FROM training.training_records");
            });
    for (String sql :
        new String[] {
          "SELECT * FROM training_link.pseudonym_links",
          "SELECT * FROM training_link.pseudonym_journey_links",
          "INSERT INTO training.training_records SELECT * FROM training.training_records",
          "UPDATE training.training_records SET sequence_index = 0",
          "DELETE FROM training.training_records",
          "CREATE TABLE training.forbidden (id integer)"
        }) {
      assertThrows(
          DataAccessException.class,
          () ->
              tx().executeWithoutResult(
                      status -> {
                        jdbc.execute("SET LOCAL ROLE learnrun_training_pipeline");
                        jdbc.execute(sql);
                      }),
          sql);
    }
    tx().executeWithoutResult(
            status -> {
              jdbc.execute("SET LOCAL ROLE learnrun_training_api");
              jdbc.queryForList("SELECT * FROM training_link.pseudonym_links");
              jdbc.queryForList("SELECT * FROM training_link.pseudonym_journey_links");
              jdbc.update("UPDATE training.training_records SET sequence_index = 0");
              jdbc.update("DELETE FROM training_link.training_jobs");
            });
    assertFalse(
        jdbc.queryForObject("SELECT current_user = 'learnrun_training_pipeline'", Boolean.class));
  }

  private static void keys(JsonNode node, String... expected) {
    Set<String> keys = new HashSet<>();
    node.fieldNames().forEachRemaining(keys::add);
    assertEquals(Set.of(expected), keys);
  }
}
