package com.learnrun.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.learnrun.shared.error.ApiException;
import com.learnrun.support.MutableClock;
import com.learnrun.weather.kma.KmaUltraShortForecastClient;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/**
 * T046: 기상청 초단기예보 응답 변환, 격자·발표 시각 캐시, 외부 장애·범위 밖 처리, 좌표 미기록(research §3).
 *
 * <p>외부 제공자는 Spring {@link MockRestServiceServer}로 고정한다. 태스크 초안의 WireMock과 같은 검증(응답 고정·상태 코드· 타임아웃
 * 예외·호출 횟수)을 새 테스트 의존성 없이 한다.
 */
@ExtendWith(OutputCaptureExtension.class)
class WeatherServiceTest {
  // 2026-10-23 14:10 KST. 14:45 전이라 발표 시각은 13:30이고 예보는 14:00부터 온다.
  private static final Instant NOW = Instant.parse("2026-10-23T05:10:00Z");
  private static final String BASE_URL = "http://kma.test/fcst";

  private final MutableClock clock = new MutableClock(NOW);
  private MockRestServiceServer server;
  private WeatherService service;

  @BeforeEach
  void setUp() {
    RestClient.Builder builder = RestClient.builder();
    server = MockRestServiceServer.bindTo(builder).build();
    WeatherProperties properties =
        new WeatherProperties(
            WeatherProperties.Provider.KMA,
            "기상청",
            Duration.ofMinutes(65),
            new WeatherProperties.Kma(
                BASE_URL, "test-key", Duration.ofSeconds(3), Duration.ofSeconds(3)));
    service =
        new WeatherService(new KmaUltraShortForecastClient(builder, properties), properties, clock);
  }

  @Test
  @DisplayName("WSD·VEC를 정시 오름차순 hours로 바꾸고 요청 시각의 정시부터 3시간만 준다")
  void convertsWindToSortedHours() {
    server
        .expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL + "/getUltraSrtFcst")))
        .andExpect(queryParam("nx", "60"))
        .andExpect(queryParam("ny", "127"))
        .andExpect(queryParam("base_date", "20261023"))
        .andExpect(queryParam("base_time", "1330"))
        .andRespond(withSuccess(kmaBody(), MediaType.APPLICATION_JSON));

    WindForecastResponse forecast = service.forecast(37.57, 126.98, 3).body();

    assertEquals("KMA_ULTRA_SHORT", forecast.provider());
    assertEquals(Instant.parse("2026-10-23T04:30:00Z"), forecast.issuedAt());
    assertEquals(NOW, forecast.servedAt());
    assertEquals("기상청", forecast.attribution());
    assertEquals(
        List.of(
            new WeatherHourResponse(Instant.parse("2026-10-23T05:00:00Z"), 3.2, 270.0),
            new WeatherHourResponse(Instant.parse("2026-10-23T06:00:00Z"), 5.0, 280.0),
            new WeatherHourResponse(Instant.parse("2026-10-23T07:00:00Z"), 4.1, 290.0)),
        forecast.hours());
    server.verify();
  }

  @Test
  @DisplayName("공공데이터포털 Decoding 키의 +, /, = 를 인코딩해서 보낸다")
  void encodesServiceKey() {
    RestClient.Builder builder = RestClient.builder();
    MockRestServiceServer keyServer = MockRestServiceServer.bindTo(builder).build();
    WeatherProperties properties =
        new WeatherProperties(
            WeatherProperties.Provider.KMA,
            "기상청",
            Duration.ofMinutes(65),
            new WeatherProperties.Kma(
                BASE_URL, "ab+c/d==", Duration.ofSeconds(3), Duration.ofSeconds(3)));
    keyServer
        .expect(requestTo(org.hamcrest.Matchers.containsString("serviceKey=ab%2Bc%2Fd%3D%3D&")))
        .andRespond(withSuccess(kmaBody(), MediaType.APPLICATION_JSON));

    new WeatherService(new KmaUltraShortForecastClient(builder, properties), properties, clock)
        .forecast(37.57, 126.98, 3);

    keyServer.verify();
  }

  @Test
  @DisplayName("45분 이후에는 지금 정시 값이 없으므로 다음 정시부터 hours개를 준다")
  void startsFromNextHourAfterNewIssue() {
    // 14:50 KST. 14:30 발표를 쓰고 예보는 15:00부터 온다.
    clock.setNow(Instant.parse("2026-10-23T05:50:00Z"));
    server
        .expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL)))
        .andExpect(queryParam("base_time", "1430"))
        .andRespond(withSuccess(issuedAt1430Body(), MediaType.APPLICATION_JSON));

    WindForecastResponse forecast = service.forecast(37.57, 126.98, 3).body();

    assertEquals(
        List.of("2026-10-23T06:00:00Z", "2026-10-23T07:00:00Z", "2026-10-23T08:00:00Z"),
        forecast.hours().stream().map(it -> it.at().toString()).toList());
  }

  @Test
  @DisplayName("같은 격자·발표 시각의 두 번째 요청은 외부를 다시 부르지 않는다")
  void cachesByGridAndIssueTime() {
    server
        .expect(ExpectedCount.once(), requestTo(org.hamcrest.Matchers.startsWith(BASE_URL)))
        .andRespond(withSuccess(kmaBody(), MediaType.APPLICATION_JSON));

    WindForecastResponse first = service.forecast(37.57, 126.98, 3).body();
    clock.setNow(NOW.plus(Duration.ofMinutes(20)));
    // 같은 격자(60, 127) 안의 다른 좌표다.
    WindForecastResponse second = service.forecast(37.56, 126.97, 3).body();

    assertEquals(first.hours(), second.hours());
    assertEquals(NOW.plus(Duration.ofMinutes(20)), second.servedAt());
    server.verify();
  }

  @Test
  @DisplayName("외부 503·타임아웃·실패 resultCode는 503 WEATHER_UNAVAILABLE이고 캐시하지 않는다")
  void providerFailuresAre503() {
    server
        .expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL)))
        .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    server
        .expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL)))
        .andRespond(withException(new SocketTimeoutException("read timed out")));
    server
        .expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL)))
        .andRespond(withSuccess(failureBody(), MediaType.APPLICATION_JSON));

    for (int i = 0; i < 3; i++) {
      ApiException error =
          assertThrows(ApiException.class, () -> service.forecast(37.57, 126.98, 3));
      assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
      assertEquals(WeatherService.UNAVAILABLE, error.getCode());
    }
    server.verify();
  }

  @Test
  @DisplayName("격자 범위 밖 좌표는 외부를 부르지 않고 422 OUT_OF_COVERAGE다")
  void outOfCoverageIs422WithoutCall() {
    ApiException error = assertThrows(ApiException.class, () -> service.forecast(51.51, -0.13, 3));

    assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, error.getStatus());
    assertEquals(KmaGridConverter.OUT_OF_COVERAGE, error.getCode());
    server.verify();
  }

  @Test
  @DisplayName("성공·실패 어느 경우에도 로그에 위도·경도 원문을 남기지 않는다")
  void doesNotLogCoordinates(CapturedOutput output) {
    server
        .expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL)))
        .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
    server
        .expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL)))
        .andRespond(withSuccess(kmaBody(), MediaType.APPLICATION_JSON));

    assertThrows(ApiException.class, () -> service.forecast(37.57, 126.98, 3));
    service.forecast(37.57, 126.98, 3);

    assertFalse(output.getAll().contains("37.57"), output.getAll());
    assertFalse(output.getAll().contains("126.98"), output.getAll());
  }

  // 정렬을 확인하려고 시각 순서를 섞었다. 14:00~16:00의 WSD·VEC와 범위 밖 17:00, 다른 항목(T1H)이 섞여 있다.
  private static String kmaBody() {
    return """
        {"response":{"header":{"resultCode":"00","resultMsg":"NORMAL_SERVICE"},
         "body":{"dataType":"JSON","items":{"item":[
          {"category":"WSD","fcstDate":"20261023","fcstTime":"1600","fcstValue":"4.1"},
          {"category":"VEC","fcstDate":"20261023","fcstTime":"1600","fcstValue":"290"},
          {"category":"T1H","fcstDate":"20261023","fcstTime":"1400","fcstValue":"15"},
          {"category":"WSD","fcstDate":"20261023","fcstTime":"1400","fcstValue":"3.2"},
          {"category":"VEC","fcstDate":"20261023","fcstTime":"1400","fcstValue":"270"},
          {"category":"WSD","fcstDate":"20261023","fcstTime":"1500","fcstValue":"5.0"},
          {"category":"VEC","fcstDate":"20261023","fcstTime":"1500","fcstValue":"280"},
          {"category":"WSD","fcstDate":"20261023","fcstTime":"1700","fcstValue":"6.0"},
          {"category":"VEC","fcstDate":"20261023","fcstTime":"1700","fcstValue":"300"}
         ]},"pageNo":1,"numOfRows":60,"totalCount":9}}}
        """;
  }

  // 14:30 발표는 15:00부터다. 표본에서 14:00 항목을 뺀다.
  private static String issuedAt1430Body() {
    return kmaBody()
        .lines()
        .filter(line -> !line.contains("\"fcstTime\":\"1400\""))
        .collect(java.util.stream.Collectors.joining(System.lineSeparator()));
  }

  private static String failureBody() {
    return """
        {"response":{"header":{"resultCode":"03","resultMsg":"NO_DATA"}}}
        """;
  }
}
