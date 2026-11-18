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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 운영 기록 정리(research R12, T072). 요청의 입력 요약·응답 원문·검사 상세와 표본 링크, 그 표본 항목의 입력 요약을 지운다. 요청 행과 사용자에게 보인
 * 문장({@code feedback_results})은 남긴다. 동의 철회는 계정 단위가 아니라 요청의 {@code consentId}가 가리키는 동의 행 단위로 지우므로,
 * 재동의 뒤 새 동의 행으로 만든 요청은 남는다. {@code purgedAt}·{@code purgeReason}은 처음 정리한 값을 유지한다.
 *
 * <p>018 주간 리포트 요청({@code weekly_report_requests})도 같은 배치·잠금 규칙으로 90일 정리한다. 사용자에게 보인 리포트({@code
 * weekly_reports})는 남긴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FeedbackPurgeService {
  // 운영 초안: 한 번에 잠그는 요청은 200건으로 제한한다. 운영 부하를 확인한 뒤 조정한다.
  static final int BATCH_SIZE = 200;
  private static final Target RUN = new Target("feedback_requests", "feedback_review_links");
  private static final Target WEEKLY =
      new Target("weekly_report_requests", "weekly_report_review_links");

  // 요청의 동의 행이 철회된 AI_FEEDBACK 행이다.
  private static final String CONSENT_WITHDRAWN =
      """
      EXISTS (SELECT 1 FROM consent_records c
              WHERE c.id = r.consent_id AND c.kind = 'AI_FEEDBACK' AND c.withdrawn_at IS NOT NULL)""";

  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final PlatformTransactionManager transactions;

  /** 001 철회 커밋 뒤 바로 지운다. 실패해도 매시 {@link FeedbackRetentionJob}이 다시 훑는다. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public void onConsentWithdrawn(ConsentWithdrawn event) {
    if (event.getKind() != ConsentKind.AI_FEEDBACK) {
      return;
    }
    int purged =
        purge(
            RUN,
            PurgeReason.CONSENT_WITHDRAWN,
            "r.consent_id = ? AND " + CONSENT_WITHDRAWN,
            event.getConsentId());
    if (purged > 0) {
      log.info("feedback purge reason=CONSENT_WITHDRAWN requests={}", purged);
    }
  }

  /** 철회된 동의 행의 요청을 배치별로 정리한다. 잠긴 요청은 다음 정리 때 다시 시도한다. */
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public int purgeWithdrawn() {
    return purge(RUN, PurgeReason.CONSENT_WITHDRAWN, CONSENT_WITHDRAWN);
  }

  /** 보관 기간이 지난 운영 입력·원문·검사 상세와 표본 대응표만 지운다. 문장·상태·지연 통계는 남긴다. */
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public int purgeExpired(Duration period) {
    return purgeExpired(RUN, period);
  }

  /** 보관 기간이 지난 주간 리포트 요청의 입력 요약·응답 원문·검사 상세와 표본 대응표를 지운다. AI 글·수치·카드는 남긴다(018 FR-034). */
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public int purgeExpiredWeekly(Duration period) {
    return purgeExpired(WEEKLY, period);
  }

  private int purgeExpired(Target target, Duration period) {
    if (period.isNegative() || period.isZero())
      throw new IllegalArgumentException("보관 기간은 양수여야 한다");
    return purge(
        target,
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
            + RUN.sensitiveLeft(),
        (rs, rowNum) -> {
          Timestamp oldest = rs.getTimestamp("oldest");
          return new Backlog(rs.getLong("requests"), oldest == null ? null : oldest.toInstant());
        });
  }

  private int purge(Target target, PurgeReason reason, String condition, Object... args) {
    TransactionTemplate batch = new TransactionTemplate(transactions);
    batch.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    int total = 0;
    while (true) {
      Integer count = batch.execute(status -> purgeBatch(target, reason, condition, args));
      if (count == null) throw new IllegalStateException("보관 정리 결과가 없다");
      total += count;
      // 다른 트랜잭션이 잠근 행만 남아도 종료한다. 다음 정기 실행이 다시 확인한다.
      if (count == 0) return total;
    }
  }

  private int purgeBatch(Target target, PurgeReason reason, String condition, Object... args) {
    List<UUID> ids =
        jdbc.queryForList(
            "SELECT r.id FROM "
                + target.requests()
                + " r WHERE "
                + condition
                + " AND "
                + target.sensitiveLeft()
                + " ORDER BY r.id LIMIT "
                + BATCH_SIZE
                + " FOR UPDATE SKIP LOCKED",
            UUID.class,
            args);
    var now = clock.instant().atOffset(ZoneOffset.UTC);
    for (UUID id : ids) {
      jdbc.update(
          "UPDATE feedback_review_items SET input_summary = NULL WHERE id IN (SELECT review_item_id FROM "
              + target.links()
              + " WHERE request_id = ?)",
          id);
      jdbc.update("DELETE FROM " + target.links() + " WHERE request_id = ?", id);
      jdbc.update(
          "UPDATE "
              + target.requests()
              + " SET input_summary = NULL, raw_response = NULL, validation = NULL,"
              + " purged_at = COALESCE(purged_at, ?), purge_reason = COALESCE(purge_reason, ?)"
              + " WHERE id = ?",
          now,
          reason.name(),
          id);
    }
    return ids.size();
  }

  /**
   * 정리 대상 요청 표와 그 표본 대응표. 두 표는 같은 민감 컬럼({@code input_summary}·{@code raw_response}·{@code
   * validation})과 {@code purged_at}·{@code purge_reason}을 갖는다.
   */
  private record Target(String requests, String links) {
    // 민감 컬럼이나 표본 링크가 하나라도 남은 요청.
    String sensitiveLeft() {
      return """
          (r.input_summary IS NOT NULL OR r.raw_response IS NOT NULL OR r.validation IS NOT NULL
           OR EXISTS (SELECT 1 FROM %s l WHERE l.request_id = r.id))"""
          .formatted(links);
    }
  }

  /**
   * @param requests 철회했는데 민감 컬럼이 남은 요청 수
   * @param oldestWithdrawnAt 그 요청들의 동의 철회 시각 중 가장 이른 값. 없으면 null
   */
  public record Backlog(long requests, @Nullable Instant oldestWithdrawnAt) {}
}
