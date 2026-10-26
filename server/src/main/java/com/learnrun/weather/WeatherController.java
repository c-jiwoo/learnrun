package com.learnrun.weather;

import com.learnrun.weather.WeatherService.WindForecastResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 005 바람 예보(specs/005-pre-run-checkin/contracts/weather-api.yaml {@code getWindForecast}). 인증은
 * SecurityConfig의 기본 규칙(로그인 필요)을 따른다. 빠진 값·범위 밖 값은 서비스가 001 Failure 400으로 바꾸도록 선택 파라미터로 받는다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class WeatherController {
  private final WeatherService service;

  @GetMapping("/weather/wind")
  public ResponseEntity<WindForecastResponse> wind(
      @RequestParam(name = "lat", required = false) @Nullable Double latitude,
      @RequestParam(name = "lon", required = false) @Nullable Double longitude,
      @RequestParam(name = "hours", required = false) @Nullable Integer hours) {
    WindForecastResult result = service.forecast(latitude, longitude, hours);
    return ResponseEntity.ok()
        .header(HttpHeaders.CACHE_CONTROL, "private, max-age=" + result.maxAgeSeconds())
        .body(result.body());
  }
}
