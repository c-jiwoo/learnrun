package com.learnrun.admin.audit;

import com.learnrun.admin.auth.AuthenticatedOperator;
import com.learnrun.shared.web.TraceIds;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 운영자 조회·조치 감사 기록(016 research R5). 추가만 하고 고치거나 지우는 경로는 없다(보관 기간 정리는 {@link
 * com.learnrun.admin.AdminRetentionJob}).
 */
@Service
@RequiredArgsConstructor
public class AdminAuditService {
  private final JdbcTemplate jdbc;
  private final Clock clock;

  /** 성공 기록. 호출한 트랜잭션 안에서 쓰므로 조회·조치가 롤백되면 같이 사라지고, 쓰지 못하면 조회·조치도 실패한다(FR-025). */
  @Transactional(propagation = Propagation.MANDATORY)
  public void record(
      AuthenticatedOperator operator,
      AuditKind kind,
      @Nullable UUID targetUserId,
      @Nullable String reason) {
    insert(operator, kind, targetUserId, reason, null);
  }

  /** 실패 기록. 바깥 트랜잭션이 롤백돼도 남도록 따로 커밋한다. */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordFailure(
      AuthenticatedOperator operator,
      AuditKind kind,
      @Nullable UUID targetUserId,
      @Nullable String reason,
      String failureCode) {
    insert(operator, kind, targetUserId, reason, failureCode);
  }

  private void insert(
      AuthenticatedOperator operator,
      AuditKind kind,
      @Nullable UUID targetUserId,
      @Nullable String reason,
      @Nullable String failureCode) {
    jdbc.update(
        """
        INSERT INTO admin_audit_log (id, occurred_at, operator_subject_hash, operator_email, kind,
            target_user_id, reason, outcome, failure_code, trace_id)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        UUID.randomUUID(),
        clock.instant().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC),
        operator.subjectHash(),
        operator.email(),
        kind.name(),
        targetUserId,
        reason,
        failureCode == null ? "SUCCEEDED" : "FAILED",
        failureCode,
        MDC.get(TraceIds.MDC_KEY));
  }
}
