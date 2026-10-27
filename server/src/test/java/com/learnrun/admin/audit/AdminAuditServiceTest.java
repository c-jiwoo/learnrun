package com.learnrun.admin.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.learnrun.admin.AdminApiTest;
import com.learnrun.admin.AdminRetentionJob;
import com.learnrun.admin.auth.AuthenticatedOperator;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** 016 T012: 감사 기록은 조회·조치와 같이 커밋·롤백되고, 실패 기록은 따로 남는다(research R5). */
class AdminAuditServiceTest extends AdminApiTest {
  @Autowired private AdminAuditService audit;
  @Autowired private AdminRetentionJob retention;
  @Autowired private TransactionTemplate transactions;

  private final AuthenticatedOperator operator =
      new AuthenticatedOperator("operator-hash", UUID.randomUUID(), OPERATOR_EMAIL, START);

  @Test
  @DisplayName("성공 기록은 트랜잭션 밖에서 부를 수 없다")
  void recordNeedsTransaction() {
    assertThrows(
        IllegalTransactionStateException.class,
        () -> audit.record(operator, AuditKind.VIEW_USER, UUID.randomUUID(), null));
  }

  @Test
  @DisplayName("바깥 트랜잭션이 롤백되면 성공 기록도 없고, 실패 기록은 남는다")
  void rollbackKeepsOnlyFailure() {
    UUID target = UUID.randomUUID();

    assertThrows(
        IllegalStateException.class,
        () ->
            transactions.executeWithoutResult(
                status -> {
                  audit.record(operator, AuditKind.REVOKE_SESSIONS, target, "기기 분실");
                  audit.recordFailure(
                      operator, AuditKind.REVOKE_SESSIONS, target, "기기 분실", "INTERNAL_ERROR");
                  throw new IllegalStateException("조치 실패");
                }));

    assertEquals(1, auditCount());
    assertEquals(
        "FAILED", jdbc.queryForObject("SELECT outcome FROM admin_audit_log", String.class));
    assertEquals(
        OPERATOR_EMAIL,
        jdbc.queryForObject("SELECT operator_email FROM admin_audit_log", String.class));
  }

  @Test
  @DisplayName("커밋되면 성공 기록이 시각과 함께 남는다")
  void committed() {
    UUID target = UUID.randomUUID();

    transactions.executeWithoutResult(
        status -> audit.record(operator, AuditKind.VIEW_USER, target, null));

    assertEquals(1, auditCount());
    assertEquals(
        START.atOffset(ZoneOffset.UTC).toInstant(),
        jdbc.queryForObject("SELECT occurred_at FROM admin_audit_log", java.sql.Timestamp.class)
            .toInstant());
  }

  @Test
  @DisplayName("1년이 지난 감사 행과 만료 7일이 지난 운영자 세션만 지운다")
  void retentionBoundary() {
    UUID target = UUID.randomUUID();
    transactions.executeWithoutResult(
        status -> audit.record(operator, AuditKind.VIEW_USER, target, null));
    clock.setNow(START.plus(Duration.ofSeconds(1)));
    transactions.executeWithoutResult(
        status -> audit.record(operator, AuditKind.VIEW_USER, target, null));
    jdbc.update(
        "INSERT INTO operator_sessions (id, subject_hash, created_at, expires_at) VALUES (?, 'h', ?, ?)",
        UUID.randomUUID(),
        START.atOffset(ZoneOffset.UTC),
        START.plus(Duration.ofHours(8)).atOffset(ZoneOffset.UTC));

    clock.setNow(START.plus(AdminRetentionJob.AUDIT_RETENTION).plusMillis(500));
    AdminRetentionJob.Result result = retention.purge();

    assertEquals(1, result.auditRows());
    assertEquals(1, result.sessions());
    assertEquals(1, auditCount());
  }

  private int auditCount() {
    return jdbc.queryForObject("SELECT count(*) FROM admin_audit_log", Integer.class);
  }
}
