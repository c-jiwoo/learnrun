package com.learnrun.friends.notify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.friends.notify.FriendRunNotificationPolicy.Decision;
import com.learnrun.friends.notify.FriendRunNotificationPolicy.Outcome;
import com.learnrun.friends.notify.FriendRunNotificationPolicy.RunFacts;
import com.learnrun.friends.relation.FriendUserDirectory;
import com.learnrun.friends.relation.FriendUserDirectory.FriendUser;
import com.learnrun.shared.event.RunAreaApplied;
import com.learnrun.shared.event.RunSection;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 친구 러닝 알림(T049, research R1·R2). 001 {@code RunAreaApplied(section=TRACKING)} 커밋 뒤 별도 쓰레드에서 받아 새
 * 트랜잭션으로 판정한다. run당 한 번만 판정하고({@code friend_run_checks} PK), 보낸 날은 달린 사람·날짜당 하나다({@code
 * friend_run_daily} PK). 판정이 커밋된 뒤 받는 사람마다 메시지를 보낸다. 실패해도 로그만 남기고 sync 응답에는 영향이 없다(010
 * FeedbackTrigger와 같은 방식).
 */
@Slf4j
@Component
public class FriendRunNotifier {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final FriendRunNotificationPolicy policy;
  private final FriendRecipientQuery recipients;
  private final FriendUserDirectory users;
  private final FriendPushPublisher publisher;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public FriendRunNotifier(
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      FriendRunNotificationPolicy policy,
      FriendRecipientQuery recipients,
      FriendUserDirectory users,
      FriendPushPublisher publisher,
      ObjectMapper objectMapper,
      Clock clock) {
    this.jdbc = jdbc;
    // 커밋 뒤 콜백 안에서 부를 수 있어(동기 executor) 원래 트랜잭션에 묻히지 않게 항상 새 트랜잭션을 연다.
    this.transaction = new TransactionTemplate(transaction.getTransactionManager());
    this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.policy = policy;
    this.recipients = recipients;
    this.users = users;
    this.publisher = publisher;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  @Async(FriendPushExecutorConfig.EXECUTOR)
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onRunAreaApplied(RunAreaApplied event) {
    if (event.getSection() != RunSection.TRACKING) {
      return;
    }
    try {
      List<FriendPushMessage> messages = transaction.execute(status -> judge(event.getRunId()));
      if (messages == null) {
        return;
      }
      for (FriendPushMessage message : messages) {
        try {
          publisher.publish(message);
        } catch (RuntimeException e) {
          log.warn("friend run push 실패 {} error={}", message, e.getClass().getSimpleName());
        }
      }
    } catch (RuntimeException e) {
      log.warn("friend run 판정 실패 error={}", e.getClass().getSimpleName());
    }
  }

  // 판정을 기록하고, 보낼 때만 받는 사람별 메시지를 돌려준다. 이미 판정한 run이면 빈 목록이다.
  List<FriendPushMessage> judge(UUID runId) {
    Run run = run(runId);
    if (run == null || run.endedAt() == null) {
      return List.of();
    }
    Instant now = clock.instant();
    boolean dayUsed =
        Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM friend_run_daily WHERE user_id = ? AND local_date = ?)",
                Boolean.class,
                run.userId(),
                run.localDate()));
    Decision decision =
        policy.evaluate(
            new RunFacts(run.endedAt(), run.movingMs(), run.zone(), run.localDate()),
            runnerPublic(run.userId()),
            now,
            dayUsed);
    if (decision == null) {
      return List.of();
    }
    Outcome outcome = decision.outcome();
    if (outcome == Outcome.SENT && !claimDay(run, runId, now, decision.today())) {
      // 같은 날 다른 run이 먼저 보냈다.
      outcome = Outcome.SKIPPED_DAY_USED;
    }
    if (!recordCheck(run, runId, outcome, now)) {
      // 같은 run을 이미 판정했다(TRACKING 보충 재반영). 위에서 잡은 날은 같은 트랜잭션이라 함께 되돌린다.
      if (outcome == Outcome.SENT) {
        jdbc.update("DELETE FROM friend_run_daily WHERE run_id = ?", runId);
      }
      return List.of();
    }
    log.info(
        "friend run check outcome={} lagMs={}",
        outcome,
        Duration.between(run.updatedAt(), now).toMillis());
    if (outcome != Outcome.SENT) {
      return List.of();
    }
    Optional<FriendUser> runner = users.findActive(run.userId());
    if (runner.isEmpty()) {
      return List.of();
    }
    List<FriendPushMessage> messages =
        recipients.recipients(run.userId()).stream()
            .map(
                recipient ->
                    FriendPushMessage.runFinished(
                        recipient.userId(),
                        recipient.accountHint(),
                        run.userId(),
                        runner.get().nickname(),
                        decision.minutes(),
                        decision.today()))
            .toList();
    jdbc.update(
        "UPDATE friend_run_daily SET recipient_count = ? WHERE run_id = ?", messages.size(), runId);
    return messages;
  }

  private boolean claimDay(Run run, UUID runId, Instant now, boolean today) {
    return jdbc.update(
            """
            INSERT INTO friend_run_daily (user_id, local_date, run_id, sent_at, recipient_count, today)
            VALUES (?, ?, ?, ?, 0, ?)
            ON CONFLICT (user_id, local_date) DO NOTHING""",
            run.userId(),
            run.localDate(),
            runId,
            now.atOffset(ZoneOffset.UTC),
            today)
        == 1;
  }

  private boolean recordCheck(Run run, UUID runId, Outcome outcome, Instant now) {
    return jdbc.update(
            """
            INSERT INTO friend_run_checks (run_id, user_id, local_date, outcome, checked_at, ended_at, moving_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (run_id) DO NOTHING""",
            runId,
            run.userId(),
            run.localDate(),
            outcome.name(),
            now.atOffset(ZoneOffset.UTC),
            run.endedAt().atOffset(ZoneOffset.UTC),
            run.movingMs())
        == 1;
  }

  private boolean runnerPublic(UUID userId) {
    List<Boolean> values =
        jdbc.queryForList(
            "SELECT friend_notification_public FROM user_profiles WHERE user_id = ?",
            Boolean.class,
            userId);
    return !values.isEmpty() && Boolean.TRUE.equals(values.get(0));
  }

  private record Run(
      UUID userId,
      @Nullable Instant endedAt,
      long movingMs,
      ZoneId zone,
      LocalDate localDate,
      Instant updatedAt) {}

  @Nullable
  private Run run(UUID runId) {
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            """
            SELECT user_id, ended_at, tracking::text AS tracking, zone_id, local_date, updated_at
            FROM runs WHERE id = ?""",
            runId);
    if (rows.isEmpty()) {
      return null;
    }
    Map<String, Object> row = rows.get(0);
    String tracking = (String) row.get("tracking");
    if (tracking == null) {
      return null;
    }
    long movingMs;
    try {
      JsonNode node = objectMapper.readTree(tracking);
      movingMs = node.path("movingMs").asLong(0);
    } catch (Exception e) {
      return null;
    }
    return new Run(
        (UUID) row.get("user_id"),
        row.get("ended_at") == null ? null : ((Timestamp) row.get("ended_at")).toInstant(),
        movingMs,
        ZoneId.of((String) row.get("zone_id")),
        ((java.sql.Date) row.get("local_date")).toLocalDate(),
        ((Timestamp) row.get("updated_at")).toInstant());
  }
}
