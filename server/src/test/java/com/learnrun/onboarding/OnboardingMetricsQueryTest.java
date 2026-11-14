package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.lang.Nullable;

/**
 * T087: quickstart 3절 지표 SQL을 테스트 데이터로 돌린다. SC-001은 온보딩에 들어온 사용자(진행 상태가 있는 사용자) 전체가 분모이고, 단계별 저장
 * 시각을 남기지 않으므로 알림 단계까지 포함한 completed_at − started_at으로 잰다(실제보다 엄격하다). SC-003은 완료한 사용자 중 추천 축·주간 빈도를
 * 모두 그대로 둔 비율이다.
 */
class OnboardingMetricsQueryTest extends EmbeddedPostgresSpringTest {
  static final String SC_001 =
      """
      SELECT avg((completed_at IS NOT NULL AND completed_at - started_at <= interval '3 minutes')::int)
      FROM onboarding_progress""";

  static final String SC_003 =
      """
      SELECT avg((axis_kept_default AND weekly_frequency_kept_default)::int)
      FROM onboarding_progress WHERE completed_at IS NOT NULL""";

  private static final Instant STARTED = Instant.parse("2026-11-02T03:00:00Z");

  @Test
  @DisplayName("SC-001은 들어온 사용자 중 3분 안에 마친 비율이다")
  void completionWithinThreeMinutes() {
    givenProgress(Duration.ofSeconds(150), true, true);
    givenProgress(Duration.ofMinutes(3), true, true);
    givenProgress(Duration.ofMinutes(4), false, true);
    givenProgress(null, null, null);

    assertEquals(0.5, jdbc.queryForObject(SC_001, Double.class), 1e-9);
  }

  @Test
  @DisplayName("SC-003은 마친 사용자 중 추천 축·주간 빈도를 모두 그대로 둔 비율이다")
  void keptRecommendations() {
    givenProgress(Duration.ofMinutes(2), true, true);
    givenProgress(Duration.ofMinutes(2), false, true);
    givenProgress(Duration.ofMinutes(2), true, false);
    givenProgress(Duration.ofMinutes(2), true, true);
    // 중간에 멈춘 사용자는 SC-003에 넣지 않는다.
    givenProgress(null, false, null);

    assertEquals(0.5, jdbc.queryForObject(SC_003, Double.class), 1e-9);
  }

  /** [took]이 null이면 목표까지 저장하고 멈춘 사용자다. */
  private void givenProgress(
      @Nullable Duration took, @Nullable Boolean axisKept, @Nullable Boolean frequencyKept) {
    UUID userId = UUID.randomUUID();
    var now = STARTED.atOffset(ZoneOffset.UTC);
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '지표러너' || left(md5(random()::text), 6), ?, 'ACTIVE', ?, ?, ?)""",
        userId,
        userId.toString(),
        now,
        now,
        today,
        HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextLong()));
    var completedAt = took == null ? null : STARTED.plus(took).atOffset(ZoneOffset.UTC);
    jdbc.update(
        """
        INSERT INTO onboarding_progress (user_id, last_saved_step, started_at, last_saved_at, completed_at,
            recommended_axis, axis_kept_default, recommended_weekly_frequency, weekly_frequency_kept_default,
            reminder_outcome, revision, updated_at)
        VALUES (?, ?, ?, ?, ?, 'DURATION', ?, 2, ?, ?, 1, now())""",
        userId,
        took == null ? "GOAL" : "COMPLETED",
        now,
        completedAt == null ? now.plusMinutes(1) : completedAt,
        completedAt,
        axisKept,
        frequencyKept,
        took == null ? null : "SKIPPED");
  }
}
