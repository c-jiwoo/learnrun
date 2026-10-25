package com.learnrun.weather;

import java.time.Instant;
import java.util.List;

/** weather-api.yaml {@code WindForecast}. {@code hours}는 {@code at} 오름차순이고 빈 목록일 수 있다. */
public record WindForecastResponse(
    String provider,
    Instant issuedAt,
    Instant servedAt,
    List<WeatherHourResponse> hours,
    String attribution) {}
