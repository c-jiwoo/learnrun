package com.learnrun.training;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@RequiredArgsConstructor
@Slf4j
public class TrainingPurgeJob {
  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final NextRunLinker linker;
  private final PlatformTransactionManager transactions;

  @Scheduled(cron = "${learnrun.training.purge-cron:0 0 * * * *}", zone = "UTC")
  public void run() {
    var now = clock.instant().atOffset(ZoneOffset.UTC);
    var tx = new TransactionTemplate(transactions);
    tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    // 계정 -> private 링크 순서. users가 먼저 지워져도 아래 대응표가 남아 정리할 수 있다.
    var users =
        jdbc.queryForList(
            "SELECT DISTINCT user_id FROM training_link.pseudonym_links ORDER BY user_id",
            UUID.class);
    for (UUID user : users) {
      try {
        tx.executeWithoutResult(status -> purgeUser(user, now));
      } catch (Exception failure) {
        log.warn("TRAINING_PURGE_FAILED");
      }
    }
    tx.executeWithoutResult(
        status ->
            jdbc.update(
                "DELETE FROM training_link.training_jobs j WHERE NOT EXISTS (SELECT FROM users u WHERE u.id"
                    + " = j.user_id)"));
  }

  private void purgeUser(UUID user, OffsetDateTime now) {
    jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", user);
    var links =
        jdbc.queryForList(
            "SELECT * FROM training_link.pseudonym_links WHERE user_id = ? FOR UPDATE", user);
    for (var link : links) {
      UUID pseudonym = (UUID) link.get("pseudonym_key");
      boolean remove =
          !jdbc.queryForList(
                  """
                  SELECT p.id FROM training_link.pseudonym_links p LEFT JOIN users u ON u.id = p.user_id
                  WHERE p.id = ? AND (p.revoked_at IS NOT NULL OR p.purge_due_at <= ? OR u.id IS NULL
                  OR (u.status = 'DELETION_PENDING' AND u.purge_at <= ?)
                  OR EXISTS (SELECT FROM consent_records c WHERE c.id = p.training_consent_id
                    AND c.user_id = p.user_id AND c.kind = 'TRAINING' AND c.withdrawn_at IS NOT NULL))
                  """,
                  link.get("id"),
                  now,
                  now)
              .isEmpty();
      if (remove) {
        jdbc.update("DELETE FROM training.training_records WHERE pseudonym_key = ?", pseudonym);
        jdbc.update(
            "DELETE FROM training_link.training_jobs WHERE run_id IN (SELECT run_id FROM"
                + " training_link.pseudonym_run_links WHERE pseudonym_link_id = ?)",
            link.get("id"));
        jdbc.update("DELETE FROM training_link.pseudonym_links WHERE id = ?", link.get("id"));
      } else {
        jdbc.update(
            "DELETE FROM training.training_records WHERE pseudonym_key = ? AND expires_at <= ?",
            pseudonym,
            now);
        // run 링크는 만료된 원본의 재수집 방지 표식으로 남긴다. 여정 대응은 남은 기록이 쓰지 않으면 지운다.
        jdbc.update(
            """
            DELETE FROM training_link.pseudonym_journey_links j WHERE j.pseudonym_link_id = ?
            AND NOT EXISTS (SELECT FROM training.training_records t WHERE t.pseudonym_key = ?
              AND t.start_conditions ->> 'journeyRefKey' = j.journey_ref_key::text)
            """,
            link.get("id"),
            pseudonym);
        linker.relink(pseudonym);
      }
    }
  }
}
