package com.learnrun.weather;

import java.time.Instant;

/** 001 {@code WeatherHour}. 풍속 m/s, 풍향은 바람이 불어오는 방향(0 이상 360 미만). */
public record WeatherHourResponse(Instant at, double windSpeedMps, double windDirectionDegrees) {}
