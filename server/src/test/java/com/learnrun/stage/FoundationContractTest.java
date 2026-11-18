package com.learnrun.stage;

import static com.learnrun.stage.FoundationSamples.applied;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.support.PostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** T078·T225: 기반 endpoint를 openapi.yaml 1.6.0과 대조한다. */
class FoundationContractTest extends PostgresIntegrationTest {
  @Test
  @DisplayName("GET consent-documents는 인증 없이 종류별 현재 문구를 돌려준다")
  void consentDocumentsArePublic() {
    MvcResult result = get(null, "/api/v1/consent-documents");

    assertEquals(200, result.getResponse().getStatus());
    JsonNode docs = json(result);
    List<String> kinds = new ArrayList<>();
    List<Boolean> required = new ArrayList<>();
    docs.forEach(
        doc -> {
          kinds.add(doc.get("kind").asText());
          required.add(doc.get("requiredForSignup").asBoolean());
        });
    assertEquals(List.of("AI_FEEDBACK", "TRAINING"), kinds);
    assertEquals(List.of(true, false), required);
    docs.forEach(
        doc -> {
          String text = doc.get("text").asText();
          List.of("목적", "항목", "보관 기간", "거부")
              .forEach(
                  it ->
                      assertTrue(text.contains(it), doc.get("kind") + " 문구에 '" + it + "' 고지가 없다"));
        });
  }

  @Test
  @DisplayName("GET me foundation은 측정 전 빈 기반 상태를 돌려준다")
  void emptyFoundation() {
    TestAccount account = createAccount();

    JsonNode state = json(get(account, "/api/v1/me/foundation"));

    assertEquals(0, state.get("revision").asLong());
    assertTrue(state.get("stage").isNull());
    assertTrue(state.get("measurements").isEmpty());
    assertTrue(state.get("journeys").isArray());
    assertTrue(state.get("journeys").isEmpty());
  }

  @Test
  @DisplayName("POST foundation sync는 1_6_0 여정과 측정 stageRuleVersion을 왕복한다")
  @SneakyThrows
  void roundTripsJourneys() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    MeasurementResult m = measurement(runId).withStageRuleVersion("stage-2.0.0");
    Journey journey = FoundationSamples.journey(UUID.randomUUID()).withStartBasisId(m.id());
    FoundationMutation body =
        mutation(0).withMeasurements(List.of(m)).withJourneys(List.of(journey));

    MvcResult synced = post(account, "/api/v1/me/foundation:sync", body);
    assertEquals(200, synced.getResponse().getStatus(), synced.getResponse().getContentAsString());

    JsonNode state = json(get(account, "/api/v1/me/foundation"));
    JsonNode saved = state.get("journeys").get(0);
    assertEquals(journey.id().toString(), saved.get("id").asText());
    assertEquals("HOLD", saved.get("kind").asText());
    assertEquals("DISTANCE", saved.get("axis").asText());
    assertEquals(10, saved.get("stageCount").asInt());
    assertEquals("MEASUREMENT", saved.get("startBasis").asText());
    assertTrue(saved.get("endedAt").isNull());
    assertTrue(saved.get("endReason").isNull());
    assertEquals(journey, objectMapper.treeToValue(saved, Journey.class));
    assertEquals("stage-2.0.0", state.get("measurements").get(0).get("stageRuleVersion").asText());
  }

  @Test
  @DisplayName("1_5_0 payload처럼 journeys와 stageRuleVersion이 없으면 빈 목록과 null로 읽는다")
  @SneakyThrows
  void readsMissingJourneyFields() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    ObjectNode body =
        objectMapper.valueToTree(mutation(0).withMeasurements(List.of(measurement(runId))));
    body.remove("journeys");
    ((ObjectNode) body.get("measurements").get(0)).remove("stageRuleVersion");

    MvcResult result = post(account, "/api/v1/me/foundation:sync", body.toString());

    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    assertTrue(json(result).get("journeys").isEmpty());
    assertTrue(json(result).get("measurements").get(0).get("stageRuleVersion").isNull());
  }

  @Test
  @DisplayName("인증 없이 me foundation을 부르면 401 오류 형식을 돌려준다")
  void requiresAuthentication() {
    MvcResult result = get(null, "/api/v1/me/foundation");

    assertEquals(401, result.getResponse().getStatus());
    assertEquals("UNAUTHENTICATED", json(result).get("error").get("code").asText());
  }

  @Test
  @DisplayName("POST foundation sync는 1_1_0 nullable challengeGoal과 estimatedTargetTimeMs를 왕복한다")
  @SneakyThrows
  void roundTripsNullableFields() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    MeasurementResult m = measurement(runId).withEstimatedTargetTimeMs(1_950_000L);
    var waiting =
        StageRegressionFixtures.awaiting(m.id(), LadderBoundary.INITIAL_SELECTION)
            .withRecommendedFirstGoal(FoundationSamples.FIRST_GOAL.withDistanceMeters(42195.0));
    UUID ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), waiting.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            m,
            waiting,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    LadderReservation reservation = applied(waiting, ladderId);
    FoundationMutation body =
        mutation(0)
            .withStage(StageRegressionFixtures.state(ladder, m.id()))
            .withMeasurements(List.of(m))
            .withLadderReservations(List.of(reservation));

    MvcResult synced = post(account, "/api/v1/me/foundation:sync", body);
    assertEquals(200, synced.getResponse().getStatus(), synced.getResponse().getContentAsString());

    JsonNode state = json(get(account, "/api/v1/me/foundation"));
    assertEquals(1, state.get("revision").asLong());
    assertTrue(state.get("stage").has("challengeGoal"));
    assertTrue(state.get("stage").get("challengeGoal").isNull());
    assertEquals(1_950_000, state.get("measurements").get(0).get("estimatedTargetTimeMs").asLong());
    assertEquals("APPLIED", state.get("ladderReservations").get(0).get("status").asText());
  }

  @Test
  @DisplayName("1_0_0 payload처럼 estimatedTargetTimeMs가 없는 측정은 null로 읽는다")
  @SneakyThrows
  void readsMissingEstimateAsNull() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    ObjectNode body =
        objectMapper.valueToTree(mutation(0).withMeasurements(List.of(measurement(runId))));
    ((ObjectNode) body.get("measurements").get(0)).remove("estimatedTargetTimeMs");

    MvcResult result = post(account, "/api/v1/me/foundation:sync", body.toString());

    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    assertTrue(json(result).get("measurements").get(0).get("estimatedTargetTimeMs").isNull());
  }

  @Test
  @DisplayName("Key Entities에 없는 최상위 필드는 400이다")
  void rejectsUnknownTopLevelField() {
    TestAccount account = createAccount();
    ObjectNode body = objectMapper.<ObjectNode>valueToTree(mutation(0)).put("score", 10);

    MvcResult result = post(account, "/api/v1/me/foundation:sync", body.toString(), false);

    assertEquals(400, result.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", json(result).get("error").get("code").asText());
    assertFalse(
        contract.validateRequest("POST", "/api/v1/me/foundation:sync", body.toString()).isEmpty());
  }

  @Test
  @DisplayName("하위 엔티티의 모르는 필드도 400이다")
  void rejectsUnknownNestedField() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    ObjectNode body =
        objectMapper.valueToTree(mutation(0).withMeasurements(List.of(measurement(runId))));
    ((ObjectNode) body.get("measurements").get(0)).put("stars", 3);

    MvcResult result = post(account, "/api/v1/me/foundation:sync", body.toString(), false);

    assertEquals(400, result.getResponse().getStatus());
    assertEquals(
        "measurements[0].stars", json(result).get("error").get("details").get("path").asText());
  }

  @Test
  @DisplayName("revision 충돌은 409 오류 형식이다")
  void revisionConflict() {
    TestAccount account = createAccount();

    MvcResult result = post(account, "/api/v1/me/foundation:sync", mutation(5));

    assertEquals(409, result.getResponse().getStatus());
    assertEquals("REVISION_CONFLICT", json(result).get("error").get("code").asText());
    assertEquals(0, json(result).get("error").get("details").get("currentRevision").asLong());
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
