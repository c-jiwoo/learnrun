package com.learnrun.assessment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.StageRegressionFixtures;
import com.learnrun.stage.StageState;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T061: Android golden 표본 출력(shared/assessment/golden-foundation-sync.json,
 * AssessmentGoldenExportTest가 만든다)을 {@code foundation:sync}로 모두 받고, {@code GET /me/foundation} 값이
 * Room에 저장한 값과 같은지 본다(quickstart 4-4·4-5). 서버는 추천 수치를 다시 계산하지 않으므로 이 재생으로 의미 일치를 확인한다(research
 * R14).
 */
class GoldenSyncAcceptanceTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/foundation:sync";
  private static final File GOLDEN = new File("../shared/assessment/golden-foundation-sync.json");

  @Test
  @Disabled("[1.6.0-보류] 1.5.0 golden 표본 전제(001 T227에서 이전 예약 값 거절). 003 T119에서 새 golden 표본으로 다시 씀")
  @DisplayName("golden 표본의 측정 결과·예약·첫 stage를 모두 받고 같은 값으로 돌려준다")
  @SneakyThrows
  void acceptsGoldenOutputs() {
    TestAccount account = createAccount();
    JsonNode golden = objectMapper.readTree(GOLDEN);
    golden.get("runs").forEach(run -> insertAssessmentRun(account.userId(), run));

    Map<UUID, MeasurementResult> measurements = new LinkedHashMap<>();
    Map<UUID, LadderReservation> reservations = new LinkedHashMap<>();
    StageState stage = null;
    long revision = 0;
    for (JsonNode mutation : golden.get("mutations")) {
      // 기기는 보낼 때 baseRevision을 붙인다. 순서대로 보내므로 앞 응답의 revision을 쓴다.
      ObjectNode body = mutation.deepCopy();
      body.put("baseRevision", revision);
      if (body.hasNonNull("stage")) {
        // 004부터 첫 StageState는 먼저 저장된 사다리를 참조한다. API 등록은 004 통합 검사에서
        // 검증하며, 여기서는 Android가 내보낸 foundation 본문을 그대로 재생한다.
        StageState initial = objectMapper.treeToValue(body.get("stage"), StageState.class);
        for (JsonNode row : body.get("ladderReservations")) {
          LadderReservation applied = objectMapper.treeToValue(row, LadderReservation.class);
          if (!initial.ladderId().equals(applied.appliedLadderId())) continue;
          StageRegressionFixtures.seedLadder(
              jdbc,
              objectMapper,
              account.userId(),
              measurements.get(applied.measurementId()),
              applied,
              initial.ladderId(),
              initial.firstStageNumber(),
              applied.appliedAt());
        }
      }
      MvcResult result = post(account, SYNC, body.toString());
      assertEquals(200, result.getResponse().getStatus(), body(result));
      revision = json(result).get("revision").asLong();

      for (JsonNode m : mutation.get("measurements")) {
        MeasurementResult value = objectMapper.treeToValue(m, MeasurementResult.class);
        measurements.put(value.id(), value);
      }
      for (JsonNode r : mutation.get("ladderReservations")) {
        LadderReservation value = objectMapper.treeToValue(r, LadderReservation.class);
        reservations.put(value.id(), value);
      }
      if (mutation.hasNonNull("stage")) {
        stage = objectMapper.treeToValue(mutation.get("stage"), StageState.class);
      }
    }

    JsonNode state = json(get(account, "/api/v1/me/foundation"));
    Map<UUID, MeasurementResult> savedMeasurements = new LinkedHashMap<>();
    state
        .get("measurements")
        .forEach(
            m -> put(savedMeasurements, objectMapper.convertValue(m, MeasurementResult.class)));
    Map<UUID, LadderReservation> savedReservations = new LinkedHashMap<>();
    state
        .get("ladderReservations")
        .forEach(
            r -> put(savedReservations, objectMapper.convertValue(r, LadderReservation.class)));

    assertTrue(measurements.size() >= 10, "golden 측정 결과가 비어 있다");
    assertEquals(measurements, savedMeasurements);
    assertEquals(reservations, savedReservations);
    assertEquals(stage, objectMapper.convertValue(state.get("stage"), StageState.class));
  }

  private static void put(Map<UUID, MeasurementResult> map, MeasurementResult value) {
    map.put(value.id(), value);
  }

  private static void put(Map<UUID, LadderReservation> map, LadderReservation value) {
    map.put(value.id(), value);
  }

  // golden 파일의 runId 그대로 ASSESSMENT run을 넣는다. run 동기화(001 US4)는 거치지 않는다.
  @SneakyThrows
  private void insertAssessmentRun(UUID userId, JsonNode run) {
    UUID runId = UUID.fromString(run.get("id").asText());
    Instant startedAt = Instant.parse(run.get("startedAt").asText());
    LocalDate local = startedAt.atZone(ZoneOffset.UTC).toLocalDate();
    LocalDate monday = local.minusDays(local.getDayOfWeek().getValue() - 1);
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
                          judgement_status, start_snapshot, judgement, updated_at)
        VALUES (?, ?, '1.1.0', 'ASSESSMENT', 'PHONE', ?, 'UTC', ?, ?, 'PENDING', CAST(? AS jsonb), NULL, ?)""",
        runId,
        userId,
        startedAt.atOffset(ZoneOffset.UTC),
        local,
        monday,
        objectMapper.writeValueAsString(Map.of("kind", "ASSESSMENT")),
        startedAt.atOffset(ZoneOffset.UTC));
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
