package com.learnrun.profile;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * purgeAt이 지난 삭제 대기 계정의 개인 데이터를 지운다(FR-004, data-model 1절). users 행을 지우면 사용자 소유 표는 FK cascade로 함께
 * 지워지고, 그 뒤로는 같은 Google subject로 새로 가입할 수 있다. 백업·개인 로그 삭제는 운영 절차가 맡는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AccountPurgeJob {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  @Scheduled(cron = "${learnrun.account-purge.cron:0 0 * * * *}", zone = "UTC")
  @Transactional
  public void run() {
    int purged = purgeDue();
    if (purged > 0) {
      log.info("삭제 기한이 지난 계정 {}개를 지웠어요", purged);
    }
  }

  /** 지운 계정 수. 끝난 가입 challenge도 함께 정리한다. */
  @Transactional
  public int purgeDue() {
    OffsetDateTime now = clock.instant().atOffset(ZoneOffset.UTC);
    int purged =
        jdbc.update("DELETE FROM users WHERE status = 'DELETION_PENDING' AND purge_at <= ?", now);
    jdbc.update("DELETE FROM auth_challenges WHERE expires_at <= ?", now);
    jdbc.update("DELETE FROM deletion_challenges WHERE expires_at <= ?", now);
    return purged;
  }
}
