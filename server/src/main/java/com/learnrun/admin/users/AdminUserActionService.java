package com.learnrun.admin.users;

import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.admin.audit.AdminAuditService;
import com.learnrun.admin.audit.AuditKind;
import com.learnrun.admin.auth.AuthenticatedOperator;
import com.learnrun.auth.SessionService;
import com.learnrun.profile.AccountDeletionService;
import com.learnrun.profile.DeletionReceipt;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ValidationException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 운영자 조치(spec US4, FR-021~025)와 푸시 조작(019 FR-026~028). 성공은 조치와 같은 트랜잭션에서 감사 로그를 쓰고, 실패는 따로 커밋해 남긴다.
 * 사유가 없거나 길면 요청이 성립하지 않아 400으로 끝내고 감사 로그에는 남기지 않는다(감사 행은 조치 사유가 필수다).
 */
@Service
@RequiredArgsConstructor
public class AdminUserActionService {
  public static final int MAX_REASON_LENGTH = 200;

  private final JdbcTemplate jdbc;
  private final SessionService sessions;
  private final AccountDeletionService deletions;
  private final AdminAuditService audit;
  private final AdminPushSender push;
  private final Clock clock;

  private record Target(String nickname) {}

  @Transactional
  public ActionRequests.RevokeResult revokeSessions(
      AuthenticatedOperator operator, UUID userId, String reason) {
    String checked = reason(reason);
    return audited(
        operator,
        AuditKind.REVOKE_SESSIONS,
        userId,
        checked,
        () -> {
          target(userId);
          int revoked = sessions.revokeAll(userId, clock.instant());
          audit.record(operator, AuditKind.REVOKE_SESSIONS, userId, checked);
          return new ActionRequests.RevokeResult(revoked);
        });
  }

  @Transactional
  public ActionRequests.DeletionResult requestDeletion(
      AuthenticatedOperator operator, UUID userId, String reason, String confirmNickname) {
    String checked = reason(reason);
    return audited(
        operator,
        AuditKind.REQUEST_DELETION,
        userId,
        checked,
        () -> {
          Target target = target(userId);
          if (!target.nickname().equals(confirmNickname)) {
            throw new ApiException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                AdminErrorCodes.NICKNAME_MISMATCH,
                "닉네임이 맞지 않아요. 다시 확인해 주세요.");
          }
          DeletionReceipt receipt =
              deletions.requestByOperator(userId).orElseThrow(this::alreadyPending);
          audit.record(operator, AuditKind.REQUEST_DELETION, userId, checked);
          return new ActionRequests.DeletionResult(
              receipt.deletionRequestedAt(), receipt.purgeAt());
        });
  }

  /** 지난주 주간 리포트를 만들고 바로 알림을 보낸다(019 FR-026). 발송은 커밋 뒤라 감사 로그를 못 남기면 나가지 않는다. */
  @Transactional
  public ActionRequests.WeeklyReportResult sendWeeklyReport(
      AuthenticatedOperator operator, UUID userId, String reason) {
    String checked = reason(reason);
    return audited(
        operator,
        AuditKind.SEND_WEEKLY_REPORT,
        userId,
        checked,
        () -> {
          target(userId);
          ActionRequests.WeeklyReportResult result = push.sendWeeklyReport(userId);
          audit.record(operator, AuditKind.SEND_WEEKLY_REPORT, userId, checked);
          return result;
        });
  }

  /** 고른 종류의 테스트 알림을 보낸다(019 FR-027). 데이터는 바꾸지 않는다. */
  @Transactional
  public ActionRequests.TestPushResult sendTestPush(
      AuthenticatedOperator operator,
      UUID userId,
      ActionRequests.TestPushType type,
      String reason) {
    String checked = reason(reason);
    return audited(
        operator,
        AuditKind.SEND_TEST_PUSH,
        userId,
        checked,
        () -> {
          target(userId);
          ActionRequests.TestPushResult result = push.sendTestPush(userId, type);
          audit.record(operator, AuditKind.SEND_TEST_PUSH, userId, checked);
          return result;
        });
  }

  /** 실패하면 오류 code와 함께 감사 로그를 따로 남기고 그대로 던진다. 예상하지 못한 오류는 INTERNAL_ERROR로 남긴다. */
  private <T> T audited(
      AuthenticatedOperator operator,
      AuditKind kind,
      UUID userId,
      String reason,
      Supplier<T> action) {
    try {
      return action.get();
    } catch (ApiException e) {
      audit.recordFailure(operator, kind, userId, reason, e.getCode());
      throw e;
    } catch (RuntimeException e) {
      audit.recordFailure(operator, kind, userId, reason, ErrorCodes.INTERNAL_ERROR);
      throw e;
    }
  }

  /** 없는 유저는 404다. 행을 잠가 같은 유저에 대한 조치를 한 번에 하나씩 처리한다. 이미 탈퇴 대기인지는 상태 전환의 조건부 UPDATE가 판단한다. */
  private Target target(UUID userId) {
    List<Target> found =
        jdbc.query(
            "SELECT nickname FROM users WHERE id = ? FOR UPDATE",
            (rs, i) -> new Target(rs.getString("nickname")),
            userId);
    if (found.isEmpty()) {
      throw new ApiException(HttpStatus.NOT_FOUND, AdminErrorCodes.USER_NOT_FOUND, "찾는 유저가 없어요.");
    }
    return found.getFirst();
  }

  private ApiException alreadyPending() {
    return new ApiException(
        HttpStatus.CONFLICT, AdminErrorCodes.ALREADY_DELETION_PENDING, "이미 탈퇴 대기예요.");
  }

  private static String reason(String reason) {
    String trimmed = reason == null ? "" : reason.strip();
    if (trimmed.isEmpty() || trimmed.length() > MAX_REASON_LENGTH) {
      throw new ValidationException(
          "사유를 1자 이상 " + MAX_REASON_LENGTH + "자 이하로 적어 주세요.", Map.of("field", "reason"));
    }
    return trimmed;
  }
}
