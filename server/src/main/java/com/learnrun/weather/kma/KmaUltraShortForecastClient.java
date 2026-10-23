package com.learnrun.weather.kma;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.weather.KmaGrid;
import com.learnrun.weather.WeatherHourResponse;
import com.learnrun.weather.WeatherProperties;
import com.learnrun.weather.WeatherProvider;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 기상청 단기예보 조회서비스의 초단기예보({@code getUltraSrtFcst})에서 풍속({@code WSD}, m/s)과 풍향({@code VEC}, deg)만
 * 읽는다(research §3). 격자만 보내고, 실패하면 원인 종류만 담은 {@link WeatherProviderException}을 던진다. 요청 URL에는 서비스 키가
 * 들어 있어 예외 메시지에 넣지 않는다.
 *
 * <p>연결·응답 타임아웃은 {@code WeatherConfig}가 builder의 request factory에 넣는다.
 */
public class KmaUltraShortForecastClient implements WeatherProvider {
  public static final String ID = "KMA_ULTRA_SHORT";
  private static final ZoneId KST = ZoneId.of("Asia/Seoul");
  private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
  private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HHmm");
  private static final String OK = "00";

  private final RestClient client;
  private final String serviceKey;

  public KmaUltraShortForecastClient(RestClient.Builder builder, WeatherProperties properties) {
    this.client = builder.baseUrl(properties.kma().baseUrl()).build();
    this.serviceKey = properties.kma().serviceKey();
  }

  @Override
  public String id() {
    return ID;
  }

  @Override
  public ProviderForecast fetch(KmaGrid grid, LocalDateTime baseTime) {
    JsonNode body;
    try {
      body =
          client
              .get()
              .uri(
                  uri ->
                      // Decoding 키의 '+', '/', '='가 그대로 나가면 '+'를 공백으로 읽는다. URI 변수로 넘겨 인코딩한다.
                      uri.path("/getUltraSrtFcst")
                          .queryParam("serviceKey", "{serviceKey}")
                          .queryParam("pageNo", 1)
                          .queryParam("numOfRows", 60)
                          .queryParam("dataType", "JSON")
                          .queryParam("base_date", baseTime.format(DATE))
                          .queryParam("base_time", baseTime.format(TIME))
                          .queryParam("nx", grid.nx())
                          .queryParam("ny", grid.ny())
                          .build(Map.of("serviceKey", serviceKey)))
              .retrieve()
              .body(JsonNode.class);
    } catch (RestClientException e) {
      throw new WeatherProviderException("기상청 호출 실패: " + e.getClass().getSimpleName(), e);
    }
    if (body == null) throw new WeatherProviderException("기상청 응답 본문 없음");
    JsonNode response = body.path("response");
    String code = response.path("header").path("resultCode").asText();
    if (!OK.equals(code)) throw new WeatherProviderException("기상청 resultCode " + code);
    return new ProviderForecast(baseTime.atZone(KST).toInstant(), hours(response));
  }

  // 같은 예보 시각의 WSD와 VEC가 모두 있는 시간만 쓴다. 범위를 벗어난 값(결측 표시 등)은 버린다.
  private static List<WeatherHourResponse> hours(JsonNode response) {
    Map<LocalDateTime, Double> speeds = new TreeMap<>();
    Map<LocalDateTime, Double> directions = new TreeMap<>();
    for (JsonNode item : response.path("body").path("items").path("item")) {
      LocalDateTime at;
      double value;
      try {
        at =
            LocalDateTime.of(
                LocalDate.parse(item.path("fcstDate").asText(), DATE),
                LocalTime.parse(item.path("fcstTime").asText(), TIME));
        value = Double.parseDouble(item.path("fcstValue").asText());
      } catch (RuntimeException e) {
        continue;
      }
      switch (item.path("category").asText()) {
        case "WSD" -> {
          if (value >= 0) speeds.put(at, value);
        }
        case "VEC" -> {
          if (value >= 0 && value <= 360) directions.put(at, value == 360 ? 0 : value);
        }
        default -> {}
      }
    }
    return speeds.entrySet().stream()
        .filter(it -> directions.containsKey(it.getKey()))
        .map(
            it ->
                new WeatherHourResponse(
                    it.getKey().atZone(KST).toInstant(),
                    it.getValue(),
                    directions.get(it.getKey())))
        .sorted(Comparator.comparing(WeatherHourResponse::at))
        .toList();
  }
}
