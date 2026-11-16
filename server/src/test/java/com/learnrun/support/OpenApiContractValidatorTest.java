package com.learnrun.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.stage.FoundationSamples;
import com.learnrun.stage.FoundationState;
import com.learnrun.stage.MeasurementResult;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 계약 검증기 자체가 openapi.yaml 1.8.0을 제대로 읽고 위반을 잡는지 본다. */
class OpenApiContractValidatorTest {
  private final OpenApiContractValidator validator = OpenApiContractValidator.shared();
  private final ObjectMapper mapper = TestObjectMapper.instance;

  @Test
  @DisplayName("계약 1_8_0을 읽고 콜론이 든 경로를 찾는다")
  void readsContract() {
    assertEquals("1.8.0", validator.getVersion());
    assertEquals("syncFoundation", validator.operationId("POST", "/api/v1/me/foundation:sync"));
    assertEquals("getFoundation", validator.operationId("GET", "/api/v1/me/foundation"));
    assertEquals(
        "withdrawConsent",
        validator.operationId("POST", "/api/v1/me/consents/" + UUID.randomUUID() + "/withdraw"));
    assertNull(validator.operationId("GET", "/api/v1/samples"));
  }

  @Test
  @DisplayName("nullable challengeGoal과 estimatedTargetTimeMs가 든 기반 상태는 통과한다")
  void acceptsNullableFields() throws Exception {
    UUID runId = UUID.randomUUID();
    MeasurementResult m = FoundationSamples.measurement(runId);
    UUID ladderId = UUID.randomUUID();
    FoundationState state =
        new FoundationState(
            1,
            Instant.parse("2026-10-19T00:00:00Z"),
            FoundationSamples.firstStage(ladderId, m.id(), null),
            List.of(FoundationSamples.weeklyFrequencyChange()),
            List.of(m, m.withId(UUID.randomUUID()).withEstimatedTargetTimeMs(null)),
            List.of(FoundationSamples.applied(FoundationSamples.awaiting(m.id()), ladderId)),
            List.of(),
            List.of());

    List<String> violations =
        validator.validateResponse(
            "GET", "/api/v1/me/foundation", 200, mapper.writeValueAsString(state));

    assertEquals(List.of(), violations);
  }

  @Test
  @DisplayName("additionalProperties false인 요청의 모르는 필드를 잡는다")
  void rejectsUnknownField() {
    ObjectNode body = mapper.<ObjectNode>valueToTree(FoundationSamples.mutation(0)).put("score", 1);

    List<String> violations =
        validator.validateRequest("POST", "/api/v1/me/foundation:sync", body.toString());

    assertTrue(violations.stream().anyMatch(it -> it.contains("score")), violations.toString());
  }

  @Test
  @DisplayName("Goal의 null 하위 값과 틀린 uuid·날짜 형식을 잡는다")
  void rejectsNullsAndFormats() {
    String goalWithNull = "{\"axis\":\"DURATION\",\"durationMs\":null}";
    assertFalse(validator.validateSchema("Goal", goalWithNull).isEmpty());

    String error =
        "{\"error\":{\"code\":\"X\",\"message\":\"m\",\"traceId\":\"t\",\"details\":{}}}";
    assertEquals(List.of(), validator.validateSchema("Error", error));
    assertFalse(validator.validateSchema("Error", "{\"error\":{\"code\":\"X\"}}").isEmpty());

    String badId =
        "{\"accessToken\":\"a\",\"refreshToken\":\"r\",\"tokenType\":\"Bearer\",\"expiresIn\":900,\"userId\":\"not-uuid\"}";
    assertFalse(validator.validateSchema("TokenPair", badId).isEmpty());
  }

  @Test
  @DisplayName("정의되지 않은 상태 코드는 default 오류 응답으로 검사한다")
  void usesDefaultResponse() {
    String error =
        "{\"error\":{\"code\":\"UNAUTHENTICATED\",\"message\":\"m\",\"traceId\":\"t\",\"details\":{}}}";

    assertEquals(List.of(), validator.validateResponse("GET", "/api/v1/me/foundation", 401, error));
    assertFalse(
        validator
            .validateResponse("GET", "/api/v1/me/foundation", 401, "{\"message\":\"x\"}")
            .isEmpty());
  }

  @Test
  @DisplayName("본문이 없어야 하는 응답과 문서에 없는 경로를 잡는다")
  void rejectsUnexpectedBodyAndPath() {
    assertEquals(List.of(), validator.validateResponse("POST", "/api/v1/auth/logout", 204, ""));
    assertFalse(validator.validateResponse("POST", "/api/v1/auth/logout", 204, "{}").isEmpty());
    assertFalse(validator.validateRequest("GET", "/api/v1/samples", null).isEmpty());
  }

  @Test
  @DisplayName("consent-documents 응답 배열을 검사한다")
  void checksConsentDocuments() {
    String ok = doc("AI_FEEDBACK");
    String bad = doc("MARKETING");

    assertEquals(
        List.of(), validator.validateResponse("GET", "/api/v1/consent-documents", 200, ok));
    assertFalse(validator.validateResponse("GET", "/api/v1/consent-documents", 200, bad).isEmpty());
  }

  private static String doc(String kind) {
    return "[{\"kind\":\""
        + kind
        + "\",\"textVersion\":\"1.0.0\",\"effectiveAt\":\"2026-10-19T00:00:00Z\",\"requiredForSignup\":true,\"text\":\"t\"}]";
  }
}
