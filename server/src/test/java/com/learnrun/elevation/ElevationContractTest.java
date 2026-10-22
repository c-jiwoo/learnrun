package com.learnrun.elevation;

import static com.learnrun.elevation.DemSampleTiles.latitude;
import static com.learnrun.elevation.DemSampleTiles.longitude;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.auth.AccessTokenClaims;
import com.learnrun.auth.AccountSessionReader;
import com.learnrun.auth.JwtService;
import com.learnrun.auth.SecurityConfig;
import com.learnrun.auth.SessionStatus;
import com.learnrun.shared.time.ClockConfig;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestTokens;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * T024: {@code specs/009-run-result-report/contracts/openapi.yaml}의 {@code lookupElevation} 계약 테스트.
 * 요청·응답을 009 계약으로 검사하고, 오류 응답은 계약이 참조하는 001 {@code Failure}로 검사한다.
 */
@WebMvcTest(controllers = ElevationController.class)
@Import({
  SecurityConfig.class,
  JwtService.class,
  ClockConfig.class,
  ElevationService.class,
  DemTileStore.class
})
@EnableConfigurationProperties(ElevationProperties.class)
@ActiveProfiles("test")
class ElevationContractTest {
  private static final String LOOKUP = "/api/v1/elevation:lookup";

  @DynamicPropertySource
  static void tiles(DynamicPropertyRegistry registry) {
    registry.add("learnrun.elevation.tile-dir", () -> DemSampleTiles.directory().toString());
  }

  @Autowired private MockMvc mockMvc;

  @Autowired private ObjectMapper objectMapper;

  @MockitoBean private AccountSessionReader sessions;

  @MockitoSpyBean private DemTileStore tiles;

  private final OpenApiContractValidator contract =
      OpenApiContractValidator.forSpec("009-run-result-report");
  private final UUID userId = UUID.randomUUID();
  private final UUID sessionId = UUID.randomUUID();
  private final String token = TestTokens.access(userId, sessionId);

  @BeforeEach
  void activeSession() {
    given(sessions.status(new AccessTokenClaims(userId, sessionId)))
        .willReturn(SessionStatus.ACTIVE);
  }

  @Test
  @DisplayName("계약 경로와 operationId가 맞다")
  void operationIsInContract() {
    assertEquals("lookupElevation", contract.operationId("POST", LOOKUP));
  }

  @Test
  @DisplayName("숫자와 null이 섞인 200 응답이 ElevationLookupResponse와 맞다")
  void okResponseMatchesContract() {
    MvcResult result =
        perform(
            authorized(),
            body(
                List.of(
                    new double[] {latitude(0.5), longitude(0.25)}, new double[] {33.0, 125.0})));

    assertEquals(200, result.getResponse().getStatus());
    contract.assertValid(result);
  }

  @Test
  @DisplayName("타일 범위 밖 점만 보내도 같은 길이의 null 목록으로 계약을 지킨다")
  void allNullMatchesContract() {
    MvcResult result = perform(authorized(), body(List.of(new double[] {-10.0, 10.0})));

    assertEquals(200, result.getResponse().getStatus());
    contract.assertValid(result);
  }

  @Test
  @DisplayName("4,001개 점·모르는 필드·빈 목록은 400이고 001 Failure 형식이다")
  void badRequestsUseFailure() {
    ObjectNode unknown = body(List.of(new double[] {37.5, 127.0}));
    unknown.put("runId", UUID.randomUUID().toString());
    ObjectNode empty = objectMapper.createObjectNode();
    empty.putArray("points");

    for (ObjectNode request :
        List.of(body(Collections.nCopies(4001, new double[] {37.5, 127.0})), unknown, empty)) {
      MvcResult result = perform(authorized(), request);
      assertEquals(400, result.getResponse().getStatus(), request.toString());
      assertFalse(contract.validateRequest("POST", LOOKUP, request.toString()).isEmpty());
      contract.assertValidResponse(result);
    }
  }

  @Test
  @DisplayName("타일이 없을 때 503 ELEVATION_UNAVAILABLE은 001 Failure 형식이고 Retry-After가 없다")
  void unavailableUsesFailure() {
    doReturn(false).when(tiles).available();
    ObjectNode request = body(List.of(new double[] {37.5, 127.0}));

    MvcResult result = perform(authorized(), request);

    assertEquals(503, result.getResponse().getStatus());
    assertEquals(ElevationService.UNAVAILABLE, error(result).get("code").asText());
    assertFalse(error(result).get("traceId").asText().isBlank());
    assertNull(result.getResponse().getHeader("Retry-After"));
    contract.assertValid(result);
  }

  @Test
  @DisplayName("token이 없으면 401이고 001 Failure 형식이다")
  void unauthenticated() {
    MvcResult result = perform(post(LOOKUP), body(List.of(new double[] {37.5, 127.0})));

    assertEquals(401, result.getResponse().getStatus());
    contract.assertValidResponse(result);
  }

  @Test
  @DisplayName("계약 검사기가 응답 dataset 누락을 잡는다")
  void validatorCatchesMissingDataset() {
    List<String> violations =
        contract.validateResponse("POST", LOOKUP, 200, "{\"elevationsMeters\":[1.0,null]}");

    assertTrue(violations.stream().anyMatch(it -> it.contains("dataset")), violations.toString());
  }

  @SneakyThrows
  private JsonNode error(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString()).get("error");
  }

  private MockHttpServletRequestBuilder authorized() {
    return post(LOOKUP).header("Authorization", "Bearer " + token);
  }

  private ObjectNode body(List<double[]> points) {
    ObjectNode body = objectMapper.createObjectNode();
    ArrayNode array = body.putArray("points");
    for (double[] p : points) {
      array.addObject().put("latitude", p[0]).put("longitude", p[1]);
    }
    return body;
  }

  @SneakyThrows
  private MvcResult perform(MockHttpServletRequestBuilder request, ObjectNode body) {
    return mockMvc
        .perform(request.contentType(MediaType.APPLICATION_JSON).content(body.toString()))
        .andReturn();
  }
}
