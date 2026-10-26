package com.learnrun.run;

import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeLogService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 시작 뒤 {@link RunExpiryProperties#after()}가 지나도 종료되지 않은 run에 {@code expired_at}을 쓴다(T179, 009
 * research 15절). 짧은 기록을 "버리기"하면 서버에 시작 영역만 남는데, 다른 기기가 {@code GET /me/runs}로 이 표시를 받아 지울 수 있게
 * revision을 올리고 change_log를 남긴다. 행은 지우지 않는다. 오프라인 기록이 늦게 오면 {@link RunSyncService}가 종료 tracking을 받을
 * 때 표시를 푼다.
 */
@Slf4j
@Component
public class RunExpiryJob {
  private final JdbcTemplate jdbc;
  private final ChangeLogService changeLog;
  private final TransactionTemplate transactions;
  private final Clock clock;
  private final RunExpiryProperties properties;

  public RunExpiryJob(
      JdbcTemplate jdbc,
      ChangeLogService changeLog,
      PlatformTransactionManager transactionManager,
      Clock clock,
      RunExpiryProperties properties) {
    this.jdbc = jdbc;
    this.changeLog = changeLog;
    this.transactions = new TransactionTemplate(transactionManager);
    this.clock = clock;
    this.properties = properties;
  }

  @Scheduled(cron = "${learnrun.run-expiry.cron:0 0 * * * *}", zone = "UTC")
  public void run() {
    int expired = expireDue();
    if (expired > 0) {
      log.info("종료되지 않은 달리기 기록 {}개를 만료로 표시했어요", expired);
    }
  }

  /** 만료로 표시한 run 수. run마다 트랜잭션을 따로 열고 계정을 잠가 같은 계정의 sync와 차례로 처리한다. */
  public int expireDue() {
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    Instant threshold = now.minus(properties.after());
    List<Candidate> candidates =
        jdbc.query(
            """
            SELECT id, user_id FROM runs
            WHERE ended_at IS NULL AND expired_at IS NULL AND started_at < ?
            ORDER BY started_at""",
            (rs, rowNum) ->
                new Candidate(rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class)),
            threshold.atOffset(ZoneOffset.UTC));
    int expired = 0;
    for (Candidate c : candidates) {
      Boolean done = transactions.execute(status -> expire(c, now, threshold));
      if (Boolean.TRUE.equals(done)) expired++;
    }
    return expired;
  }

  // 잠근 뒤 조건을 다시 본다. 그 사이 종료 tracking이 들어왔으면 건너뛴다.
  private boolean expire(Candidate c, Instant now, Instant threshold) {
    changeLog.lockAccount(c.userId());
    List<Long> revisions =
        jdbc.queryForList(
            """
            UPDATE runs SET expired_at = ?, revision = revision + 1, updated_at = ?
            WHERE id = ? AND ended_at IS NULL AND expired_at IS NULL AND started_at < ?
            RETURNING revision""",
            Long.class,
            now.atOffset(ZoneOffset.UTC),
            now.atOffset(ZoneOffset.UTC),
            c.id(),
            threshold.atOffset(ZoneOffset.UTC));
    if (revisions.isEmpty()) return false;
    long revision = Objects.requireNonNull(revisions.get(0));
    changeLog.append(c.userId(), ChangeEntityType.RUN, c.id(), revision, now);
    return true;
  }

  private record Candidate(UUID id, UUID userId) {}
}
