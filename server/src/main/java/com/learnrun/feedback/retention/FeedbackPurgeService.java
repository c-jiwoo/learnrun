package com.learnrun.feedback.retention;

import com.learnrun.consent.ConsentKind;
import com.learnrun.feedback.application.PurgeReason;
import com.learnrun.shared.event.ConsentWithdrawn;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 운영 기록 정리(research R12, T072). 요청의 입력 요약·응답 원문·검사 상세와 표본 링크, 그 표본 항목의 입력 요약을 지운다. 요청 행과 사용자에게 보인
 * 문장({@code feedback_results})은 남긴다. 동의 철회는 계정 단위가 아니라 요청의 {@code consentId}가 가리키는 동의 행 단위로 지우므로,
 * 재동의 뒤 새 동의 행으로 만든 요청은 남는다. {@code purgedAt}·{@code purgeReason}은 처음 정리한 값을 유지한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackPurgeService {
  // 민감 컬럼이나 표본 링크가 하나라도 남은 요청.
  private static final String SENSITIVE_LEFT =
      """
      (r.input_summary IS NOT NULL OR r.raw_response IS NOT NULL OR r.validation IS NOT NULL
       OR EXISTS (SELECT 1 FROM feedback_review_links l WHERE l.request_id = r.id))""";

  // 요청의 동의 행이 철회된 AI_FEEDBACK 행이다.
  private static final String CONSENT_WITHDRAWN =
      """
      EXISTS (SELECT 1 FROM consent_records c
              WHERE c.id = r.consent_id AND c.kind = 'AI_FEEDBACK' AND c.withdrawn_at IS NOT NULL)""";

  private final JdbcTemplate jdbc;
  private final Clock clock;

  /** 001 철회 커밋 뒤 바로 지운다. 실패해도 매시 {@link FeedbackRetentionJob}이 다시 훑는다. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void onConsentWithdrawn(ConsentWithdrawn event) {
    if (event.getKind() != ConsentKind.AI_FEEDBACK) {
      return;
    }
    int purged =
        purge(
            PurgeReason.CONSENT_WITHDRAWN,
            "r.consent_id = ? AND " + CONSENT_WITHDRAWN,
            event.getConsentId());
    if (purged > 0) {
      log.info("feedback purge reason=CONSENT_WITHDRAWN requests={}", purged);
    }
  }

  /** 철회된 동의 행에 묶였는데 아직 정리하지 않은 요청을 모두 정리한다. 정리한 요청 수. */
  @Transactional
  public int purgeWithdrawn() {
    return purge(PurgeReason.CONSENT_WITHDRAWN, CONSENT_WITHDRAWN);
  }

  /** 보관 기간이 지난 운영 입력·원문·검사 상세와 표본 대응표만 지운다. 문장·상태·지연 통계는 남긴다. */
  @Transactional
  public int purgeExpired(Duration period) {
    if (period.isNegative() || period.isZero())
      throw new IllegalArgumentException("보관 기간은 양수여야 한다");
    return purge(
        PurgeReason.RETENTION,
        "r.created_at < ?",
        clock.instant().minus(period).atOffset(ZoneOffset.UTC));
  }

  /** 철회했는데 아직 민감 컬럼이 남은 요청 수와 그중 가장 오래된 철회 시각(운영 지표, SC-008). */
  @Transactional(readOnly = true)
  public Backlog withdrawnBacklog() {
    return jdbc.queryForObject(
        """
        SELECT count(*) AS requests, min(c.withdrawn_at) AS oldest
        FROM feedback_requests r JOIN consent_records c ON c.id = r.consent_id
        WHERE c.kind = 'AI_FEEDBACK' AND c.withdrawn_at IS NOT NULL AND """
            + SENSITIVE_LEFT,
        (rs, rowNum) -> {
          Timestamp oldest = rs.getTimestamp("oldest");
          return new Backlog(rs.getLong("requests"), oldest == null ? null : oldest.toInstant());
        });
  }

  private int purge(PurgeReason reason, String condition, Object... args) {
    List<UUID> ids =
        jdbc.queryForList(
            "SELECT r.id FROM feedback_requests r WHERE "
                + condition
                + " AND "
                + SENSITIVE_LEFT
                + " FOR UPDATE",
            UUID.class,
            args);
    var now = clock.instant().atOffset(ZoneOffset.UTC);
    for (UUID id : ids) {
      jdbc.update(
          """
          UPDATE feedback_review_items SET input_summary = NULL
          WHERE id IN (SELECT review_item_id FROM feedback_review_links WHERE request_id = ?)""",
          id);
      jdbc.update("DELETE FROM feedback_review_links WHERE request_id = ?", id);
      jdbc.update(
          """
          UPDATE feedback_requests
          SET input_summary = NULL, raw_response = NULL, validation = NULL,
              purged_at = COALESCE(purged_at, ?), purge_reason = COALESCE(purge_reason, ?)
          WHERE id = ?""",
          now,
          reason.name(),
          id);
    }
    return ids.size();
  }

  /**
   * @param requests 철회했는데 민감 컬럼이 남은 요청 수
   * @param oldestWithdrawnAt 그 요청들의 동의 철회 시각 중 가장 이른 값. 없으면 null
   */
  public record Backlog(long requests, @Nullable Instant oldestWithdrawnAt) {}
}
