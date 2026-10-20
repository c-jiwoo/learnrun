package com.learnrun.run;

import java.time.Instant;

public record WeatherHour(Instant at, double windSpeedMps, double windDirectionDegrees) {}
