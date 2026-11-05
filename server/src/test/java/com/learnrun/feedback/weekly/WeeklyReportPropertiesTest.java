package com.learnrun.feedback.weekly;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class WeeklyReportPropertiesTest {
  @Test
  void 값이_없으면_research_R15_초안_값을_쓴다() {
    WeeklyReportProperties properties = bind(Map.of());

    assertTrue(properties.enabled());
    assertEquals(LocalTime.of(3, 0), properties.generateAt());
    assertEquals(LocalTime.of(9, 0), properties.deadlineAt());
    assertEquals(LocalTime.of(9, 0), properties.notifyAt());
    assertEquals(LocalTime.of(21, 0), properties.notifyUntil());
    assertEquals(Duration.ofDays(7), properties.lateWindow());
    assertEquals(1, properties.maxRegenerations());
    assertEquals(3, properties.maxAttempts());
    assertEquals(Duration.ofMinutes(30), properties.attemptWindow());
    assertEquals(Duration.ofSeconds(60), properties.gmsTimeout());
    assertEquals(14, properties.maxRunLines());
    assertEquals(90, properties.maxSentenceLength());
    assertEquals(700, properties.maxTotalLength());
    assertEquals(Duration.ofMinutes(10), properties.tick());
    assertEquals(Duration.ofMinutes(5), properties.notifyTick());
    assertEquals(Duration.ofSeconds(120), properties.worker().lease());
    assertNull(properties.clockOverride());
  }

  @Test
  void 시각은_HH_mm으로_받는다() {
    WeeklyReportProperties properties =
        bind(
            Map.of(
                "learnrun.feedback.weekly.generate-at", "04:30",
                "learnrun.feedback.weekly.notify-until", "20:00"));

    assertEquals(LocalTime.of(4, 30), properties.generateAt());
    assertEquals(LocalTime.of(20, 0), properties.notifyUntil());
  }

  @Test
  void 범위를_벗어난_값은_바인딩에서_거절한다() {
    for (Map<String, String> invalid :
        List.of(
            Map.of("learnrun.feedback.weekly.generate-at", "09:00"),
            Map.of("learnrun.feedback.weekly.notify-until", "08:00"),
            Map.of("learnrun.feedback.weekly.late-window", "0d"),
            Map.of("learnrun.feedback.weekly.max-regenerations", "2"),
            Map.of("learnrun.feedback.weekly.max-regenerations", "-1"),
            Map.of("learnrun.feedback.weekly.max-attempts", "0"),
            Map.of("learnrun.feedback.weekly.max-attempts", "4"),
            Map.of("learnrun.feedback.weekly.attempt-window", "0m"),
            Map.of("learnrun.feedback.weekly.gms-timeout", "-1s"),
            Map.of("learnrun.feedback.weekly.max-run-lines", "0"),
            Map.of("learnrun.feedback.weekly.max-run-lines", "15"),
            Map.of("learnrun.feedback.weekly.max-sentence-length", "0"),
            Map.of("learnrun.feedback.weekly.max-total-length", "80"),
            Map.of("learnrun.feedback.weekly.tick", "0s"),
            Map.of("learnrun.feedback.weekly.notify-tick", "0s"),
            Map.of("learnrun.feedback.weekly.worker.lease", "0s"),
            Map.of("learnrun.feedback.weekly.worker.lease", "60s"),
            Map.of("learnrun.feedback.weekly.gms-timeout", "180s"))) {
      assertThrows(BindException.class, () -> bind(invalid), invalid.toString());
    }
  }

  @Test
  void 고정_시각은_local_test_프로필에서만_쓴다() {
    WeeklyReportProperties properties =
        bind(Map.of("learnrun.feedback.weekly.clock-override", "2026-11-09T03:05:00+09:00"));
    OffsetDateTime expected = OffsetDateTime.parse("2026-11-09T03:05:00+09:00");

    assertEquals(Optional.of(expected), properties.clockOverrideFor(List.of("local")));
    assertEquals(Optional.of(expected), properties.clockOverrideFor(List.of("json-logs", "test")));
    assertEquals(Optional.empty(), properties.clockOverrideFor(List.of()));
    assertEquals(Optional.empty(), properties.clockOverrideFor(List.of("json-logs")));
    assertEquals(Optional.empty(), bind(Map.of()).clockOverrideFor(List.of("local")));
  }

  private static WeeklyReportProperties bind(Map<String, String> values) {
    return new Binder(new MapConfigurationPropertySource(values))
        .bindOrCreate("learnrun.feedback.weekly", WeeklyReportProperties.class);
  }
}
