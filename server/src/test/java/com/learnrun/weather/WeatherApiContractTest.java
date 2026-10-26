package com.learnrun.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.auth.AccessTokenClaims;
import com.learnrun.auth.AccountSessionReader;
import com.learnrun.auth.JwtService;
import com.learnrun.auth.SecurityConfig;
import com.learnrun.auth.SessionStatus;
import com.learnrun.shared.time.ClockConfig;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestTokens;
import java.nio.file.Path;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * T047: {@code specs/005-pre-run-checkin/contracts/weather-api.yaml}의 {@code getWindForecast} 계약
 * 테스트. 오류 응답은 계약이 참조하는 001 {@code Failure}로 검사한다. 외부 호출이 없도록 FAKE provider(기본값)로 띄운다.
 */
// 개발 PC에 기상청 서비스 키가 있어도 실제 API를 부르지 않도록 고정 표본 제공자를 쓴다.
@WebMvcTest(controllers = WeatherController.class, properties = "learnrun.weather.provider=fake")
@Import({
  SecurityConfig.class,
  JwtService.class,
  ClockConfig.class,
  WeatherConfig.class,
  WeatherService.class
})
@EnableConfigurationProperties(WeatherProperties.class)
@ActiveProfiles("test")
class WeatherApiContractTest {
  private static final String WIND = "/api/v1/weather/wind";

  @Autowired private MockMvc mockMvc;

  @Autowired private ObjectMapper objectMapper;

  @MockitoBean private AccountSessionReader sessions;

  private final OpenApiContractValidator contract =
      new OpenApiContractValidator(
          OpenApiContractValidator.defaultSpecPath()
              .toAbsolutePath()
              .normalize()
              .getParent()
              .getParent()
              .getParent()
              .resolve(Path.of("005-pre-run-checkin", "contracts", "weather-api.yaml")));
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
    assertEquals("getWindForecast", contract.operationId("GET", WIND));
  }

  @Test
  @DisplayName("200 응답이 WindForecast와 맞고 private max-age Cache-Control을 붙인다")
  void okResponseMatchesContract() {
    MvcResult result = perform(authorized("?lat=37.57&lon=126.98"));

    assertEquals(200, result.getResponse().getStatus());
    contract.assertValid(result);
    JsonNode body = json(result);
    assertEquals("FAKE", body.get("provider").asText());
    assertTrue(body.get("hours").size() <= 3, body.toString());
    String cacheControl = result.getResponse().getHeader("Cache-Control");
    assertTrue(cacheControl != null && cacheControl.matches("private, max-age=\\d+"), cacheControl);
  }

  @Test
  @DisplayName("hours를 지정하면 그 개수 안에서 돌려주고 최대 6개다")
  void hoursParameter() {
    MvcResult result = perform(authorized("?lat=37.57&lon=126.98&hours=6"));

    assertEquals(200, result.getResponse().getStatus());
    contract.assertValid(result);
    assertTrue(json(result).get("hours").size() <= 6);
  }

  @Test
  @DisplayName("범위 밖 위도·hours, 빠진 경도는 400이고 001 Failure 형식이다")
  void badRequestsUseFailure() {
    for (String query :
        List.of("?lat=91&lon=126.98", "?lat=37.57&lon=126.98&hours=7", "?lat=37.57")) {
      MvcResult result = perform(authorized(query));

      assertEquals(400, result.getResponse().getStatus(), query);
      contract.assertValidResponse(result);
    }
  }

  @Test
  @DisplayName("격자 범위 밖은 422 OUT_OF_COVERAGE이고 001 Failure 형식이다")
  void outOfCoverageUsesFailure() {
    MvcResult result = perform(authorized("?lat=51.51&lon=-0.13"));

    assertEquals(422, result.getResponse().getStatus());
    assertEquals(KmaGridConverter.OUT_OF_COVERAGE, json(result).get("error").get("code").asText());
    contract.assertValidResponse(result);
  }

  @Test
  @DisplayName("token이 없으면 401이고 001 Failure 형식이다")
  void unauthenticated() {
    MvcResult result = perform(get(WIND + "?lat=37.57&lon=126.98"));

    assertEquals(401, result.getResponse().getStatus());
    contract.assertValidResponse(result);
  }

  @Test
  @DisplayName("계약 검사기가 응답 attribution 누락을 잡는다")
  void validatorCatchesMissingAttribution() {
    List<String> violations =
        contract.validateResponse(
            "GET",
            WIND,
            200,
            "{\"provider\":\"FAKE\",\"issuedAt\":\"2026-10-23T04:30:00Z\","
                + "\"servedAt\":\"2026-10-23T05:10:00Z\",\"hours\":[]}");

    assertTrue(
        violations.stream().anyMatch(it -> it.contains("attribution")), violations.toString());
  }

  private MockHttpServletRequestBuilder authorized(String query) {
    return get(WIND + query).header("Authorization", "Bearer " + token);
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  @SneakyThrows
  private MvcResult perform(MockHttpServletRequestBuilder request) {
    return mockMvc.perform(request).andReturn();
  }
}
