package com.learnrun.feedback.weekly.schedule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** T037: 사용자 시간대는 가장 최근에 시작한 run의 zone이고, run이 없으면 주간 리포트 대상이 아니다(research R4). */
class UserZoneResolverTest extends EmbeddedPostgresIntegrationTest {
  @Autowired UserZoneResolver resolver;

  @Test
  void 가장_최근에_시작한_run의_zone을_쓴다() {
    TestAccount account = createAccount();
    run(account, Instant.parse("2026-10-19T22:00:00Z"), "Asia/Seoul");
    run(account, Instant.parse("2026-10-21T22:00:00Z"), "Asia/Seoul");

    assertEquals(Optional.of(ZoneId.of("Asia/Seoul")), resolver.resolve(account.userId()));
  }

  @Test
  void 최근_run이_다른_zone이면_그_zone을_쓴다() {
    TestAccount account = createAccount();
    run(account, Instant.parse("2026-10-19T22:00:00Z"), "Asia/Seoul");
    run(account, Instant.parse("2026-10-23T14:00:00Z"), "America/New_York");
    // 늦게 동기화된 예전 run은 시작 시각 기준으로 밀린다.
    run(account, Instant.parse("2026-10-20T22:00:00Z"), "Asia/Seoul");

    assertEquals(Optional.of(ZoneId.of("America/New_York")), resolver.resolve(account.userId()));
  }

  @Test
  void run이_없으면_대상이_아니다() {
    TestAccount account = createAccount();

    assertTrue(resolver.resolve(account.userId()).isEmpty());
  }

  private UUID run(TestAccount account, Instant startedAt, String zone) {
    UUID runId = insertRun(account.userId(), "MAINTENANCE", startedAt, "PENDING", null, null);
    jdbc.update("UPDATE runs SET zone_id = ? WHERE id = ?", zone, runId);
    return runId;
  }
}
