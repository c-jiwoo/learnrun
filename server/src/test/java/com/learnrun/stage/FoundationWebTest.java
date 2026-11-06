package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.auth.AccessTokenClaims;
import com.learnrun.auth.AccountSessionReader;
import com.learnrun.auth.JwtService;
import com.learnrun.auth.SecurityConfig;
import com.learnrun.auth.SessionStatus;
import com.learnrun.consent.ConsentDocument;
import com.learnrun.consent.ConsentDocumentController;
import com.learnrun.consent.ConsentDocumentService;
import com.learnrun.consent.ConsentKind;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.time.ClockConfig;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestTokens;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * DB 없이 웹 계층을 확인한다: JWT 필터·SecurityConfig, 공통 오류 응답 형식, 모르는 필드 400, 공개 경로. 응답은 모두 openapi.yaml과
 * 대조한다.
 */
@WebMvcTest(controllers = {FoundationController.class, ConsentDocumentController.class})
@Import({SecurityConfig.class, JwtService.class, ClockConfig.class})
@ActiveProfiles("test")
class FoundationWebTest {
  private static final String FOUNDATION = "/api/v1/me/foundation";
  private static final String SYNC = "/api/v1/me/foundation:sync";
  private static final String CONSENT_DOCUMENTS = "/api/v1/consent-documents";

  @Autowired private MockMvc mockMvc;

  @Autowired private ObjectMapper objectMapper;

  @MockitoBean private FoundationSyncService service;

  @MockitoBean private AccountSessionReader sessions;

  @MockitoBean private ConsentDocumentService consentDocuments;

  private final OpenApiContractValidator contract = OpenApiContractValidator.shared();
  private final UUID userId = UUID.randomUUID();
  private final UUID sessionId = UUID.randomUUID();
  private final String token = TestTokens.access(userId, sessionId);
  private final FoundationState emptyState =
      new FoundationState(
          0,
          Instant.parse("2026-10-19T00:00:00Z"),
          null,
          List.of(),
          List.of(),
          List.of(),
          List.of(),
          List.of());

  @BeforeEach
  void activeSession() {
    given(sessions.status(new AccessTokenClaims(userId, sessionId)))
        .willReturn(SessionStatus.ACTIVE);
  }

  @Test
  @DisplayName("유효한 access token이면 JWT subject 계정으로 기반 상태를 읽는다")
  void readsWithValidToken() {
    given(service.get(userId)).willReturn(emptyState);

    MvcResult result = perform(bearer(get(FOUNDATION), token));

    assertEquals(200, result.getResponse().getStatus());
    contract.assertValid(result);
  }

  @Test
  @DisplayName("token이 없거나 깨졌거나 session이 폐기됐으면 401이다")
  void rejectsMissingOrRevokedToken() {
    given(sessions.status(new AccessTokenClaims(userId, sessionId)))
        .willReturn(SessionStatus.REVOKED);

    List.of(get(FOUNDATION), bearer(get(FOUNDATION), "broken"), bearer(get(FOUNDATION), token))
        .forEach(
            request -> {
              MvcResult result = perform(request);
              assertEquals(401, result.getResponse().getStatus());
              assertEquals(ErrorCodes.UNAUTHENTICATED, error(result).get("code").asText());
              contract.assertValidResponse(result);
            });
    verifyNoInteractions(service);
  }

  @Test
  @DisplayName("삭제 대기 계정은 403 ACCOUNT_BLOCKED이다")
  void blocksPendingDeletion() {
    given(sessions.status(new AccessTokenClaims(userId, sessionId)))
        .willReturn(SessionStatus.ACCOUNT_BLOCKED);

    MvcResult result = perform(bearer(get(FOUNDATION), token));

    assertEquals(403, result.getResponse().getStatus());
    assertEquals(ErrorCodes.ACCOUNT_BLOCKED, error(result).get("code").asText());
    contract.assertValidResponse(result);
  }

  @Test
  @DisplayName("동의 문구 조회는 token 없이 열려 있고 깨진 token도 막지 않는다")
  void consentDocumentsArePublic() {
    ConsentDocument doc =
        new ConsentDocument(
            ConsentKind.AI_FEEDBACK, "1.0.0", Instant.parse("2026-10-19T00:00:00Z"), true, "본문");
    given(consentDocuments.current()).willReturn(List.of(doc));

    List.of(get(CONSENT_DOCUMENTS), bearer(get(CONSENT_DOCUMENTS), "broken"))
        .forEach(
            request -> {
              MvcResult result = perform(request);
              assertEquals(200, result.getResponse().getStatus());
              contract.assertValid(result);
            });
  }

  @Test
  @DisplayName("모르는 필드·타입이 다른 값·필수 값 누락은 400 VALIDATION_FAILED이다")
  void rejectsMalformedBody() {
    ObjectNode valid = objectMapper.valueToTree(FoundationSamples.mutation(0));
    ObjectNode missing = valid.deepCopy();
    missing.remove("goalChanges");
    List<Map.Entry<ObjectNode, String>> bodies =
        List.of(
            Map.entry(valid.deepCopy().put("score", 1), "score"),
            Map.entry(valid.deepCopy().put("baseRevision", "1"), "baseRevision"),
            Map.entry(valid.deepCopy().put("baseRevision", 1.5), "baseRevision"),
            Map.entry(missing, "goalChanges"));

    bodies.forEach(
        entry -> {
          ObjectNode body = entry.getKey();
          MvcResult result = perform(json(bearer(post(SYNC), token), body.toString()));
          assertEquals(400, result.getResponse().getStatus(), body.toString());
          assertEquals(ErrorCodes.VALIDATION_FAILED, error(result).get("code").asText());
          assertEquals(entry.getValue(), error(result).get("details").get("path").asText());
          contract.assertValidResponse(result);
        });
    verifyNoInteractions(service);
  }

  @Test
  @DisplayName("서비스의 충돌·업무 규칙 예외는 계약의 오류 형식으로 나간다")
  void writesServiceErrors() throws Exception {
    given(service.sync(eq(userId), any()))
        .willThrow(
            new ConflictException(
                ErrorCodes.REVISION_CONFLICT, "충돌", Map.of("currentRevision", 2)));

    MvcResult result =
        perform(
            json(
                bearer(post(SYNC), token),
                objectMapper.writeValueAsString(FoundationSamples.mutation(0))));

    assertEquals(409, result.getResponse().getStatus());
    JsonNode body = error(result);
    assertEquals(ErrorCodes.REVISION_CONFLICT, body.get("code").asText());
    assertEquals(2, body.get("details").get("currentRevision").asInt());
    assertFalse(body.get("traceId").asText().isBlank());
    contract.assertValid(result);
  }

  @Test
  @DisplayName("없는 경로도 같은 오류 형식이다")
  void unknownPathUsesErrorFormat() {
    MvcResult result = perform(bearer(get("/api/v1/me/unknown"), token));

    assertEquals(404, result.getResponse().getStatus());
    assertEquals(ErrorCodes.NOT_FOUND, error(result).get("code").asText());
  }

  @SneakyThrows
  private MvcResult perform(MockHttpServletRequestBuilder request) {
    return mockMvc.perform(request).andReturn();
  }

  @SneakyThrows
  private JsonNode error(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString()).get("error");
  }

  private static MockHttpServletRequestBuilder bearer(
      MockHttpServletRequestBuilder request, String value) {
    return request.header("Authorization", "Bearer " + value);
  }

  private static MockHttpServletRequestBuilder json(
      MockHttpServletRequestBuilder request, String body) {
    return request.contentType(MediaType.APPLICATION_JSON).content(body);
  }
}
