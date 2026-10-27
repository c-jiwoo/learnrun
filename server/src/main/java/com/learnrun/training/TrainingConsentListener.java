package com.learnrun.training;

import com.learnrun.consent.ConsentKind;
import com.learnrun.shared.event.AccountDeletionRequested;
import com.learnrun.shared.event.ConsentWithdrawn;
import java.time.ZoneOffset;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class TrainingConsentListener {
  private final JdbcTemplate jdbc;
  private final NextRunLinker linker;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void withdrawn(ConsentWithdrawn event) {
    if (event.getKind() != ConsentKind.TRAINING) return;
    lockLinks(event.getUserId());
    jdbc.update(
        """
        UPDATE training_link.pseudonym_links SET revoked_at = COALESCE(revoked_at, ?),
        purge_due_at = LEAST(purge_due_at, ?) WHERE user_id = ? AND training_consent_id = ?
        """,
        event.getWithdrawnAt().atOffset(ZoneOffset.UTC),
        event.getWithdrawnAt().plusSeconds(86400).atOffset(ZoneOffset.UTC),
        event.getUserId(),
        event.getConsentId());
    clearConnections(event.getUserId());
  }

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void accountDeleted(AccountDeletionRequested event) {
    lockLinks(event.getUserId());
    jdbc.update(
        """
        UPDATE training_link.pseudonym_links SET purge_due_at = LEAST(purge_due_at, (SELECT purge_at FROM users WHERE id = ?))
        WHERE user_id = ?
        """,
        event.getUserId(),
        event.getUserId());
    clearConnections(event.getUserId());
  }

  private void clearConnections(java.util.UUID userId) {
    jdbc.queryForList(
            "SELECT pseudonym_key FROM training_link.pseudonym_links WHERE user_id = ?",
            java.util.UUID.class,
            userId)
        .forEach(linker::relink);
  }

  private void lockLinks(java.util.UUID userId) {
    // 수집·정리와 같은 계정 -> private 순서. 계정이 이미 삭제돼도 남은 링크는 정리한다.
    jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", userId);
    jdbc.queryForList(
        "SELECT id FROM training_link.pseudonym_links WHERE user_id = ? FOR UPDATE", userId);
  }
}
