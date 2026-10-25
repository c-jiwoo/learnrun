package com.learnrun.weather;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 외부 바람 예보 제공자 port(research §3). 격자만 받고 원본 좌표는 받지 않는다. 실패하면 {@link WeatherProviderException}을 던지고,
 * 서비스가 503으로 바꾼다.
 */
public interface WeatherProvider {
  /** 응답 {@code provider} 값. */
  String id();

  /**
   * @param baseTime 발표 시각(한국 시간). 초단기예보는 매시 30분에 발표한다.
   */
  ProviderForecast fetch(KmaGrid grid, LocalDateTime baseTime);

  /** 응답 {@code attribution}. 실제 제공자는 설정 값({@code learnrun.weather.attribution})을 그대로 쓴다. */
  default String attribution(String configured) {
    return configured;
  }

  /** 제공자가 준 시간별 값. {@code hours}는 {@code at} 오름차순이다. */
  record ProviderForecast(Instant issuedAt, List<WeatherHourResponse> hours) {}

  class WeatherProviderException extends RuntimeException {
    public WeatherProviderException(String message) {
      super(message);
    }

    public WeatherProviderException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}
