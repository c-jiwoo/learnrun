package com.learnrun.feedback.weekly.schedule;

import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 사용자 시간대를 정한다(research R4, 2026-11-05 확정). 서버에는 프로필 시간대가 없으므로 그 사용자가 가장 최근에 시작한 run의 {@code
 * zone_id}를 쓴다. run이 없으면 주간 리포트 대상이 아니다.
 */
@Component
@RequiredArgsConstructor
public class UserZoneResolver {
  private final JdbcTemplate jdbc;

  public Optional<ZoneId> resolve(UUID userId) {
    List<String> zones =
        jdbc.queryForList(
            """
            SELECT zone_id FROM runs WHERE user_id = ?
            ORDER BY started_at DESC, id DESC
            LIMIT 1""",
            String.class,
            userId);
    if (zones.isEmpty()) {
      return Optional.empty();
    }
    try {
      return Optional.of(ZoneId.of(zones.get(0)));
    } catch (DateTimeException e) {
      // 001이 시작 때 검사한 값이라 생기지 않는다. 생기면 그 사용자만 건너뛴다.
      return Optional.empty();
    }
  }
}
