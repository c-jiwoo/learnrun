package com.learnrun.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.learnrun.shared.error.ApiException;
import com.learnrun.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** 제공자 선택: 서비스 키 없는 kma는 가짜 값 대신 503, fake는 출처를 기상청으로 쓰지 않는다. */
class WeatherConfigTest {
  private final MutableClock clock = new MutableClock(Instant.parse("2026-10-23T05:10:00Z"));

  private static WeatherProperties properties(WeatherProperties.Provider provider, String key) {
    return new WeatherProperties(
        provider,
        "기상청",
        Duration.ofMinutes(65),
        new WeatherProperties.Kma(
            "http://kma.test/fcst", key, Duration.ofSeconds(3), Duration.ofSeconds(3)));
  }

  @Test
  @DisplayName("kma인데 서비스 키가 비어 있으면 가짜 예보 대신 503 WEATHER_UNAVAILABLE이다")
  void missingKeyIs503() {
    WeatherProperties properties = properties(WeatherProperties.Provider.KMA, "");
    WeatherProvider provider = new WeatherConfig().weatherProvider(properties, null);
    WeatherService service = new WeatherService(provider, properties, clock);

    ApiException error = assertThrows(ApiException.class, () -> service.forecast(37.57, 126.98, 3));

    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
    assertEquals(WeatherService.UNAVAILABLE, error.getCode());
  }

  @Test
  @DisplayName("fake 제공자의 출처는 기상청이 아니라 테스트 데이터다")
  void fakeIsNotAttributedToKma() {
    WeatherProperties properties = properties(WeatherProperties.Provider.FAKE, "");
    WeatherProvider provider = new WeatherConfig().weatherProvider(properties, null);

    WindForecastResponse body =
        new WeatherService(provider, properties, clock).forecast(37.57, 126.98, 3).body();

    assertEquals(FakeWeatherProvider.ID, body.provider());
    assertEquals(FakeWeatherProvider.ATTRIBUTION, body.attribution());
  }
}
