package com.learnrun.admin;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 1년 지난 감사 로그(spec FR-026)와 만료 뒤 7일 지난 운영자 세션(016 data-model 1절)을 지운다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminRetentionJob {
  public static final Duration AUDIT_RETENTION = Duration.ofDays(365);
  public static final Duration SESSION_RETENTION = Duration.ofDays(7);

  private final JdbcTemplate jdbc;
  private final Clock clock;

  @Scheduled(cron = "${learnrun.admin.retention-cron:0 30 4 * * *}", zone = "UTC")
  public void run() {
    Result result = purge();
    if (result.auditRows() > 0 || result.sessions() > 0) {
      log.info("어드민 보관 기간 정리: 감사 로그 {}행, 운영자 세션 {}행", result.auditRows(), result.sessions());
    }
  }

  public record Result(int auditRows, int sessions) {}

  @Transactional
  public Result purge() {
    OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
    int auditRows =
        jdbc.update(
            "DELETE FROM admin_audit_log WHERE occurred_at < ?", now.minus(AUDIT_RETENTION));
    int sessions =
        jdbc.update(
            "DELETE FROM operator_sessions WHERE expires_at < ?", now.minus(SESSION_RETENTION));
    return new Result(auditRows, sessions);
  }
}
