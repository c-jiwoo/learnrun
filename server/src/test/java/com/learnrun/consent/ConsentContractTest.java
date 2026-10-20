package com.learnrun.consent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.io.UnsupportedEncodingException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T117: `GET·POST /me/consents`, `POST /me/consents/{consentId}/withdraw`를 openapi.yaml 1.1.0과
 * 대조한다(embedded PostgreSQL 16).
 */
class ConsentContractTest extends EmbeddedPostgresIntegrationTest {
  private static final String CONSENTS = "/api/v1/me/consents";

  @Test
  @DisplayName("동의가 없는 계정은 빈 이력과 종류별 NOT_GRANTED를 받는다")
  void emptyAccountIsNotGranted() throws Exception {
    TestAccount account = createAccount();

    JsonNode view = json(get(account, CONSENTS));

    assertTrue(view.get("records").isEmpty());
    assertEquals(
        List.of("AI_FEEDBACK", "TRAINING"),
        list(view.get("effective")).stream().map(it -> it.get("kind").asText()).toList());
    assertTrue(
        list(view.get("effective")).stream()
            .allMatch(
                it ->
                    it.get("status").asText().equals("NOT_GRANTED")
                        && it.get("consentId").isNull()));
  }

  @Test
  @DisplayName("현재 문구에 동의하면 201 ConsentRecord를 주고 효력이 GRANTED가 된다")
  void recordCurrentVersionGrants() throws Exception {
    TestAccount account = createAccount();

    MvcResult result =
        record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION, UUID.randomUUID());

    assertEquals(201, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    JsonNode created = json(result);
    assertEquals("AI_FEEDBACK", created.get("kind").asText());
    assertEquals(ConsentSamples.SEED_VERSION, created.get("textVersion").asText());
    assertTrue(created.get("withdrawnAt").isNull() && created.get("withdrawalObservedAt").isNull());
    assertEquals(created.get("agreedAt"), created.get("serverReceivedAt"));

    JsonNode view = json(get(account, CONSENTS));
    assertEquals(List.of(created), list(view.get("records")));
    JsonNode ai =
        single(view.get("effective"), it -> it.get("kind").asText().equals("AI_FEEDBACK"));
    assertEquals("GRANTED", ai.get("status").asText());
    assertEquals(created.get("id"), ai.get("consentId"));
    assertEquals(
        "NOT_GRANTED",
        single(view.get("effective"), it -> it.get("kind").asText().equals("TRAINING"))
            .get("status")
            .asText());
  }

  @Test
  @DisplayName("1_1_0 agreedObservedAt을 보내면 그 시각을 agreedAt으로 쓰고 서버 수신 시각은 따로 둔다")
  void agreedObservedAtBecomesAgreedAt() throws Exception {
    TestAccount account = createAccount();
    Instant observed = Instant.now().minusSeconds(600).truncatedTo(ChronoUnit.MILLIS);
    Map<String, String> body =
        Map.of(
            "mutationId",
            UUID.randomUUID().toString(),
            "kind",
            "TRAINING",
            "textVersion",
            ConsentSamples.SEED_VERSION,
            "agreedObservedAt",
            observed.toString());

    MvcResult result = post(account, CONSENTS, body, true);

    assertEquals(201, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    JsonNode created = json(result);
    assertEquals(observed, Instant.parse(created.get("agreedAt").asText()));
    assertTrue(Instant.parse(created.get("serverReceivedAt").asText()).isAfter(observed));
  }

  @Test
  @DisplayName("현재가 아닌 문구 버전은 409 CONSENT_VERSION_CHANGED다")
  void staleVersionIsConflict() throws Exception {
    TestAccount account = createAccount();

    MvcResult result = record(account, ConsentKind.TRAINING, "0.9.0", UUID.randomUUID());

    assertEquals(409, result.getResponse().getStatus());
    JsonNode error = json(result).get("error");
    assertEquals("CONSENT_VERSION_CHANGED", error.get("code").asText());
    assertEquals(
        ConsentSamples.SEED_VERSION, error.get("details").get("currentTextVersion").asText());
  }

  @Test
  @DisplayName("같은 mutationId는 원래 응답을 돌려주고 다른 body는 409 MUTATION_CONFLICT다")
  void sameMutationIdReplays() throws Exception {
    TestAccount account = createAccount();
    UUID mutationId = UUID.randomUUID();
    JsonNode first =
        json(record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION, mutationId));

    MvcResult again =
        record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION, mutationId);
    assertEquals(201, again.getResponse().getStatus());
    assertEquals(first, json(again));

    MvcResult other =
        record(account, ConsentKind.TRAINING, ConsentSamples.SEED_VERSION, mutationId);
    assertEquals(409, other.getResponse().getStatus());
    assertEquals("MUTATION_CONFLICT", json(other).get("error").get("code").asText());
  }

  @Test
  @DisplayName("철회하면 200 ConsentRecord에 철회 시각이 있고 재시도도 같은 결과다")
  void withdrawReturnsWithdrawnRecord() throws Exception {
    TestAccount account = createAccount();
    String id =
        json(record(account, ConsentKind.TRAINING, ConsentSamples.SEED_VERSION, UUID.randomUUID()))
            .get("id")
            .asText();
    Instant observedAt = Instant.now();

    MvcResult result = withdraw(account, id, observedAt);

    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    JsonNode withdrawn = json(result);
    assertEquals(id, withdrawn.get("id").asText());
    assertTrue(
        !withdrawn.get("withdrawnAt").isNull() && !withdrawn.get("withdrawalObservedAt").isNull());

    MvcResult retry = withdraw(account, id, observedAt.plusSeconds(30));
    assertEquals(200, retry.getResponse().getStatus());
    assertEquals(withdrawn, json(retry));
    JsonNode training =
        single(
            json(get(account, CONSENTS)).get("effective"),
            it -> it.get("kind").asText().equals("TRAINING"));
    assertEquals("WITHDRAWN", training.get("status").asText());
    assertEquals(id, training.get("consentId").asText());
  }

  @Test
  @DisplayName("없는 동의나 다른 계정의 동의를 철회하면 404다")
  void withdrawUnknownOrOthersIsNotFound() throws Exception {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    String othersId =
        json(record(other, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION, UUID.randomUUID()))
            .get("id")
            .asText();

    for (String id : List.of(UUID.randomUUID().toString(), othersId)) {
      MvcResult result = withdraw(account, id, Instant.now());
      assertEquals(404, result.getResponse().getStatus());
      assertEquals("NOT_FOUND", json(result).get("error").get("code").asText());
    }
    assertTrue(
        single(json(get(other, CONSENTS)).get("records"), it -> true).get("withdrawnAt").isNull());
  }

  @Test
  @DisplayName("계약에 없는 필드는 400이고 인증이 없으면 401이다")
  void unknownFieldIsBadRequestAndAnonymousIsUnauthorized() throws Exception {
    TestAccount account = createAccount();
    Map<String, String> body =
        Map.of(
            "mutationId",
            UUID.randomUUID().toString(),
            "kind",
            "AI_FEEDBACK",
            "textVersion",
            ConsentSamples.SEED_VERSION,
            "agreedAt",
            Instant.now().toString());

    MvcResult unknown = post(account, CONSENTS, body, false);
    assertEquals(400, unknown.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", json(unknown).get("error").get("code").asText());

    MvcResult anonymous = get(null, CONSENTS);
    assertEquals(401, anonymous.getResponse().getStatus());
    assertEquals("UNAUTHENTICATED", json(anonymous).get("error").get("code").asText());
  }

  @Test
  @DisplayName("필수 필드가 빠지거나 null이면 400이고 details에 그 필드 경로가 있다")
  void missingRequiredFieldIsBadRequestWithPath() throws Exception {
    TestAccount account = createAccount();
    Map<String, String> missing =
        Map.of("mutationId", UUID.randomUUID().toString(), "kind", "AI_FEEDBACK");

    MvcResult created = post(account, CONSENTS, missing, false);
    assertEquals(400, created.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", json(created).get("error").get("code").asText());
    assertEquals("textVersion", json(created).get("error").get("details").get("path").asText());

    String id =
        json(record(account, ConsentKind.TRAINING, ConsentSamples.SEED_VERSION, UUID.randomUUID()))
            .get("id")
            .asText();
    String nullObservedAt = "{\"mutationId\":\"" + UUID.randomUUID() + "\",\"observedAt\":null}";

    MvcResult withdrawn = post(account, CONSENTS + "/" + id + "/withdraw", nullObservedAt, false);
    assertEquals(400, withdrawn.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", json(withdrawn).get("error").get("code").asText());
    assertEquals("observedAt", json(withdrawn).get("error").get("details").get("path").asText());
  }

  private MvcResult record(
      TestAccount account, ConsentKind kind, String textVersion, UUID mutationId) {
    return post(
        account,
        CONSENTS,
        Map.of(
            "mutationId", mutationId.toString(), "kind", kind.name(), "textVersion", textVersion),
        true);
  }

  private MvcResult withdraw(TestAccount account, String consentId, Instant observedAt) {
    return post(
        account,
        CONSENTS + "/" + consentId + "/withdraw",
        Map.of("mutationId", UUID.randomUUID().toString(), "observedAt", observedAt.toString()),
        true);
  }

  private JsonNode json(MvcResult result)
      throws JsonProcessingException, UnsupportedEncodingException {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private static List<JsonNode> list(JsonNode array) {
    List<JsonNode> nodes = new ArrayList<>();
    array.forEach(nodes::add);
    return nodes;
  }

  // Kotlin single처럼 조건에 맞는 원소가 정확히 하나가 아니면 실패한다.
  private static JsonNode single(JsonNode array, Predicate<JsonNode> predicate) {
    List<JsonNode> matched = list(array).stream().filter(predicate).toList();
    if (matched.size() != 1) {
      throw new IllegalArgumentException("조건에 맞는 원소가 " + matched.size() + "개다");
    }
    return matched.get(0);
  }
}
