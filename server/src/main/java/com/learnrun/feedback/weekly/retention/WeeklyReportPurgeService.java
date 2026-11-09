package com.learnrun.feedback.weekly.retention;

import com.learnrun.consent.ConsentKind;
import com.learnrun.feedback.application.PurgeReason;
import com.learnrun.shared.event.ConsentWithdrawn;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 주간 요청 운영 기록 정리(spec FR-034, research R13). 요청의 입력 요약·응답 원문·검사 상세와 표본 링크, 그 표본 항목의 입력 요약을 지운다. 요청
 * 행의 상태·지연 통계와 사용자에게 보인 리포트({@code weekly_reports}의 수치·카드·AI 글·상태)는 남긴다. 010 {@code
 * FeedbackPurgeService}와 같은 배치·잠금 규칙이다.
 *
 * <p>동의 철회는 요청의 {@code consent_id}가 가리키는 동의 행이 철회됐는지로 본다. 재동의 뒤 새 동의 행으로 만든 요청은 남는다. {@code
 * purged_at}·{@code purge_reason}은 처음 정리한 값을 유지한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeeklyReportPurgeService {
  // 운영 초안: 010과 같이 한 번에 잠그는 요청은 200건으로 제한한다.
  static final int BATCH_SIZE = 200;

  // 민감 컬럼이나 표본 링크가 하나라도 남은 요청.
  private static final String SENSITIVE_LEFT =
      """
      (r.input_summary IS NOT NULL OR r.raw_response IS NOT NULL OR r.validation IS NOT NULL
       OR EXISTS (SELECT 1 FROM weekly_report_review_links l WHERE l.request_id = r.id))""";

  // 요청의 동의 행이 철회된 AI_FEEDBACK 행이다.
  private static final String CONSENT_WITHDRAWN =
      """
      EXISTS (SELECT 1 FROM consent_records c
              WHERE c.id = r.consent_id AND c.kind = 'AI_FEEDBACK' AND c.withdrawn_at IS NOT NULL)""";

  private final JdbcTemplate jdbc;
  private final Clock clock;
  private final PlatformTransactionManager transactions;

  /** 001 철회 커밋 뒤 그 사용자의 주간 요청을 바로 정리한다. 실패해도 매시 {@code FeedbackRetentionJob}이 다시 훑는다. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public void onConsentWithdrawn(ConsentWithdrawn event) {
    if (event.getKind() != ConsentKind.AI_FEEDBACK) {
      return;
    }
    int purged =
        purge(
            PurgeReason.CONSENT_WITHDRAWN,
            "r.user_id = ? AND " + CONSENT_WITHDRAWN,
            event.getUserId());
    if (purged > 0) {
      log.info("weekly report purge reason=CONSENT_WITHDRAWN requests={}", purged);
    }
  }

  /** 철회된 동의 행의 주간 요청을 배치별로 정리한다. 잠긴 요청은 다음 정리 때 다시 시도한다. */
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  public int purgeWithdrawn() {
    return purge(PurgeReason.CONSENT_WITHDRAWN, CONSENT_WITHDRAWN);
  }

  private int purge(PurgeReason reason, String condition, Object... args) {
    TransactionTemplate batch = new TransactionTemplate(transactions);
    batch.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    int total = 0;
    while (true) {
      Integer count = batch.execute(status -> purgeBatch(reason, condition, args));
      if (count == null) {
        throw new IllegalStateException("주간 요청 정리 결과가 없다");
      }
      total += count;
      // 다른 트랜잭션이 잠근 행만 남아도 끝낸다. 다음 정기 실행이 다시 확인한다.
      if (count == 0) {
        return total;
      }
    }
  }

  private int purgeBatch(PurgeReason reason, String condition, Object... args) {
    List<UUID> ids =
        jdbc.queryForList(
            "SELECT r.id FROM weekly_report_requests r WHERE "
                + condition
                + " AND "
                + SENSITIVE_LEFT
                + " ORDER BY r.id LIMIT "
                + BATCH_SIZE
                + " FOR UPDATE SKIP LOCKED",
            UUID.class,
            args);
    var now = clock.instant().atOffset(ZoneOffset.UTC);
    for (UUID id : ids) {
      jdbc.update(
          """
          UPDATE feedback_review_items SET input_summary = NULL
          WHERE id IN (SELECT review_item_id FROM weekly_report_review_links WHERE request_id = ?)""",
          id);
      jdbc.update("DELETE FROM weekly_report_review_links WHERE request_id = ?", id);
      jdbc.update(
          """
          UPDATE weekly_report_requests
          SET input_summary = NULL, raw_response = NULL, validation = NULL,
              purged_at = COALESCE(purged_at, ?), purge_reason = COALESCE(purge_reason, ?)
          WHERE id = ?""",
          now,
          reason.name(),
          id);
    }
    return ids.size();
  }
}
