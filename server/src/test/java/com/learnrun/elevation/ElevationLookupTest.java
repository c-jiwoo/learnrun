package com.learnrun.elevation;

import static com.learnrun.elevation.DemSampleTiles.latitude;
import static com.learnrun.elevation.DemSampleTiles.longitude;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.auth.AccessTokenClaims;
import com.learnrun.auth.AccountSessionReader;
import com.learnrun.auth.JwtService;
import com.learnrun.auth.SecurityConfig;
import com.learnrun.auth.SessionStatus;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.time.ClockConfig;
import com.learnrun.support.TestTokens;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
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

/**
 * T023: 서버 DEM 조회. 코드로 만든 GeoTIFF 샘플 타일({@link DemSampleTiles})에서 쌍선형 보간 값, 바다·범위 밖 null, 타일이 없을 때
 * null, 타일이 없을 때 503 {@code ELEVATION_UNAVAILABLE}, 4,001개 400, 응답 {@code dataset}, 로그에 좌표·고도 값이
 * 없는지 본다(contracts/openapi.yaml, research 6절).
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
class ElevationLookupTest {
  private static final String LOOKUP = "/api/v1/elevation:lookup";

  @DynamicPropertySource
  static void tiles(DynamicPropertyRegistry registry) {
    registry.add("learnrun.elevation.tile-dir", () -> DemSampleTiles.directory().toString());
  }

  @Autowired private MockMvc mockMvc;

  @Autowired private ObjectMapper objectMapper;

  @MockitoBean private AccountSessionReader sessions;

  @MockitoSpyBean private DemTileStore tiles;

  private final UUID userId = UUID.randomUUID();
  private final UUID sessionId = UUID.randomUUID();
  private final String token = TestTokens.access(userId, sessionId);

  @BeforeEach
  void activeSession() {
    given(sessions.status(new AccessTokenClaims(userId, sessionId)))
        .willReturn(SessionStatus.ACTIVE);
  }

  private static DemTileStore store(Path dir) {
    return new DemTileStore(
        new ElevationProperties("copernicus-glo30", dir, 2, Duration.ofMinutes(5)),
        Clock.systemUTC());
  }

  @Test
  @DisplayName("칸 중심 사이 점은 둘레 네 칸 값으로 쌍선형 보간한다")
  void bilinear() {
    DemTileStore store = store(DemSampleTiles.directory());

    // (0,0)=100, (1,0)=120, (0,1)=110, (1,1)=150에서 col 0.25·row 0.5 지점.
    // 위 105, 아래 120 → 105 + 0.5 × 15 = 112.5
    Double value = store.elevation(latitude(0.5), longitude(0.25));

    assertNotNull(value);
    assertEquals(112.5, value, 1e-6);
  }

  @Test
  @DisplayName("칸 중심 점은 그 칸 값이고 가장자리 반 칸은 가장자리 값으로 붙인다")
  void pixelCenterAndEdge() {
    DemTileStore store = store(DemSampleTiles.directory());

    assertEquals(160.0, store.elevation(latitude(1), longitude(2)), 1e-6);
    // 왼쪽 위 모서리 바로 안쪽(칸 중심보다 바깥)은 (0,0) 값.
    assertEquals(100.0, store.elevation(38.0 - 0.001, 126.0 + 0.001), 1e-6);
  }

  @Test
  @DisplayName("바다(nodata) 칸으로 둘러싸인 점과 타일 범위 밖 점은 null이다")
  void seaAndOutsideAreNull() {
    DemTileStore store = store(DemSampleTiles.directory());

    assertNull(store.elevation(latitude(1), longitude(4)));
    assertNull(store.elevation(33.0, 125.0));
  }

  @Test
  @DisplayName("해안 점은 바다 칸을 빼고 육지 칸 가중치만으로 보간한다")
  void coastUsesLandOnly() {
    DemTileStore store = store(DemSampleTiles.directory());

    // col 2(160)와 col 3(바다) 사이. 바다를 빼면 160만 남는다.
    assertEquals(160.0, store.elevation(latitude(1), longitude(2.5)), 1e-6);
  }

  @Test
  @DisplayName("타일 폴더가 없거나 비었거나 설정이 없어도 만들 때 실패하지 않고, 조회는 503 ELEVATION_UNAVAILABLE이다")
  void missingTilesAreUnavailable(@TempDir Path empty) {
    DemTileStore missing = store(empty.resolve("not-there"));
    DemTileStore blank = store(empty);
    DemTileStore unset =
        new DemTileStore(
            new ElevationProperties("copernicus-glo30", null, 2, Duration.ofMinutes(5)),
            Clock.systemUTC());
    ElevationLookupRequest request =
        new ElevationLookupRequest(List.of(new LatLng(latitude(0), longitude(0))));

    for (DemTileStore store : List.of(missing, blank, unset)) {
      assertEquals(0, store.tileCount());
      assertFalse(store.available());
      ApiException e =
          assertThrows(ApiException.class, () -> new ElevationService(store).lookup(request));
      assertEquals(503, e.getStatus().value());
      assertEquals(ElevationService.UNAVAILABLE, e.getCode());
    }
    assertTrue(store(DemSampleTiles.directory()).available());
  }

  @Test
  @DisplayName("타일이 없으면 HTTP 503 ELEVATION_UNAVAILABLE이고 Retry-After는 없다")
  void unavailableOverHttp() {
    doReturn(false).when(tiles).available();

    MvcResult result = perform(body(List.of(new double[] {latitude(0), longitude(0)})));

    assertEquals(503, result.getResponse().getStatus());
    assertEquals(ElevationService.UNAVAILABLE, json(result).get("error").get("code").asText());
    assertNull(result.getResponse().getHeader("Retry-After"));
  }

  @Test
  @DisplayName("타일이 없어도 형식이 틀린 요청은 400이 먼저다")
  void badRequestBeforeUnavailable() {
    doReturn(false).when(tiles).available();

    MvcResult result =
        perform(body(java.util.Collections.nCopies(4001, new double[] {37.5, 127.0})));

    assertEquals(400, result.getResponse().getStatus());
  }

  @Test
  @DisplayName("타일 캐시가 꽉 차도 다시 읽어 같은 값을 준다")
  void reloadsEvictedTiles(@TempDir Path dir) {
    DemSampleTiles.write(dir.resolve("a.tif"));
    DemTileStore store =
        new DemTileStore(
            new ElevationProperties("copernicus-glo30", dir, 1, Duration.ofMinutes(5)),
            Clock.systemUTC());

    Double first = store.elevation(latitude(0), longitude(0));
    Double again = store.elevation(latitude(0), longitude(0));

    assertEquals(100.0, first, 1e-6);
    assertEquals(first, again);
  }

  @Test
  @DisplayName("POST /elevation:lookup은 입력 순서대로 고도를 주고 dataset을 함께 준다")
  void lookupResponse() {
    MvcResult result =
        perform(
            body(
                List.of(
                    new double[] {latitude(0.5), longitude(0.25)},
                    new double[] {33.0, 125.0},
                    new double[] {latitude(1), longitude(2)})));

    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertEquals("copernicus-glo30", body.get("dataset").asText());
    JsonNode values = body.get("elevationsMeters");
    assertEquals(3, values.size());
    assertEquals(112.5, values.get(0).asDouble(), 1e-6);
    assertTrue(values.get(1).isNull());
    assertEquals(160.0, values.get(2).asDouble(), 1e-6);
  }

  @Test
  @DisplayName("점이 4,001개면 400이고 4,000개는 받는다")
  void rejectsTooManyPoints() {
    double[] point = {latitude(0), longitude(0)};

    MvcResult tooMany = perform(body(java.util.Collections.nCopies(4001, point)));
    MvcResult limit = perform(body(java.util.Collections.nCopies(4000, point)));

    assertEquals(400, tooMany.getResponse().getStatus());
    assertEquals(ErrorCodes.VALIDATION_FAILED, json(tooMany).get("error").get("code").asText());
    assertEquals("points", json(tooMany).get("error").get("details").get("path").asText());
    assertEquals(200, limit.getResponse().getStatus());
    assertEquals(4000, json(limit).get("elevationsMeters").size());
  }

  @Test
  @DisplayName("빈 목록·범위 밖 위경도·null 점은 400이다")
  void rejectsInvalidPoints() {
    ObjectNode empty = objectMapper.createObjectNode();
    empty.putArray("points");
    ObjectNode nullPoint = objectMapper.createObjectNode();
    nullPoint.putArray("points").addNull();

    List<ObjectNode> bodies =
        List.of(
            empty,
            body(List.of(new double[] {90.5, 126.0})),
            body(List.of(new double[] {37.0, -180.5})),
            nullPoint);

    for (ObjectNode request : bodies) {
      MvcResult result = perform(request);
      assertEquals(400, result.getResponse().getStatus(), request.toString());
      assertEquals(ErrorCodes.VALIDATION_FAILED, json(result).get("error").get("code").asText());
    }
  }

  @Test
  @DisplayName("요청 좌표와 응답 고도는 DEBUG 로그에도 남지 않는다")
  void doesNotLogCoordinates() {
    Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    Level previous = root.getLevel();
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    root.addAppender(appender);
    root.setLevel(Level.DEBUG);
    try {
      perform(body(List.of(new double[] {37.566535, 126.977969})));
      perform(body(List.of(new double[] {latitude(0.5), longitude(0.25)})));
      perform(body(java.util.Collections.nCopies(4001, new double[] {37.566535, 126.977969})));
    } finally {
      root.detachAppender(appender);
      root.setLevel(previous);
    }

    assertFalse(appender.list.isEmpty(), "DEBUG 로그를 받았는지 확인");
    for (ILoggingEvent event : appender.list) {
      String text = event.getFormattedMessage() + throwableText(event.getThrowableProxy());
      for (String secret : List.of("37.566", "126.977", "37.99", "126.0075", "112.5")) {
        assertFalse(text.contains(secret), () -> "로그에 좌표·고도: " + text);
      }
    }
  }

  private static String throwableText(IThrowableProxy proxy) {
    StringBuilder text = new StringBuilder();
    for (IThrowableProxy p = proxy; p != null; p = p.getCause()) {
      text.append(' ').append(p.getClassName()).append(": ").append(p.getMessage());
    }
    return text.toString();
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
  private MvcResult perform(ObjectNode body) {
    return mockMvc
        .perform(
            post(LOOKUP)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body.toString()))
        .andReturn();
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
