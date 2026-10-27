package com.learnrun.engagement.api;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.engagement.notification.NotificationSettingsService;
import com.learnrun.engagement.notification.NotificationSettingsService.Settings;
import com.learnrun.engagement.xp.XpAwardService;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /me/engagement}(012 openapi EngagementSummary, T071). 앱 시작·새 기기 복원 때 누적 XP·최고 연속 기록·알림
 * 설정을 한 번에 돌려준다. 현재 연속 수는 앱이 주 결과로 다시 계산한다. 조회 전에 빠진 적립을 메운다(T022 reconcile).
 */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class EngagementController {
  private final JdbcTemplate jdbc;
  private final XpAwardService xp;
  private final NotificationSettingsService settings;

  @GetMapping("/engagement")
  public EngagementSummary get(@AuthenticationPrincipal AuthenticatedUser user) {
    UUID userId = user.userId();
    xp.reconcile(userId);
    Integer total =
        jdbc.queryForObject(
            "SELECT COALESCE(SUM(amount), 0)::int FROM xp_awards WHERE user_id = ?",
            Integer.class,
            userId);
    Integer best =
        jdbc
            .queryForList(
                "SELECT best_streak FROM streak_best WHERE user_id = ?", Integer.class, userId)
            .stream()
            .findFirst()
            .orElse(0);
    return new EngagementSummary(total == null ? 0 : total, best, settings.get(userId));
  }

  public record EngagementSummary(int xpTotal, int bestStreak, Settings settings) {}
}
