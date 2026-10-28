package com.learnrun.friends.request;

import com.learnrun.friends.FriendsProperties;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 끝난 요청 행 정리(T032, data-model 3절). 만료 시각이 지난 대기·거절 요청을 만료로 바꾸고, 만료 뒤 보관 기간(초안 30일)이 지난 만료·취소·거절 행을
 * 지운다. 수락된 요청은 친구 관계의 출처라 남긴다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FriendRequestExpiryJob {
  private final JdbcTemplate jdbc;
  private final FriendsProperties properties;
  private final Clock clock;

  @Scheduled(cron = "${learnrun.friends.expiry-job.cron:0 0 4 * * *}", zone = "UTC")
  @Transactional
  public void run() {
    Instant now = clock.instant();
    int expired =
        jdbc.update(
            """
            UPDATE friend_requests SET status = 'EXPIRED'
            WHERE status IN ('PENDING', 'REJECTED') AND expires_at <= ?""",
            now.atOffset(ZoneOffset.UTC));
    int deleted =
        jdbc.update(
            """
            DELETE FROM friend_requests
            WHERE status IN ('EXPIRED', 'CANCELLED', 'REJECTED') AND expires_at <= ?""",
            now.minus(properties.expiryJob().retention()).atOffset(ZoneOffset.UTC));
    log.info("friend request expiry expired={} deleted={}", expired, deleted);
  }
}
