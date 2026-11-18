package com.learnrun.admin.users;

import com.learnrun.admin.auth.AdminSecurityConfig;
import com.learnrun.admin.auth.AuthenticatedOperator;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * contracts/openapi.yaml
 * searchUsers·getUserDetail·listUserActivity·revokeUserSessions·requestUserDeletion·
 * sendUserWeeklyReport·sendUserTestPush·injectUserRuns·completeUserFirstAssessment.
 */
@RestController
@RequestMapping(AdminSecurityConfig.ADMIN_API + "/users")
@RequiredArgsConstructor
public class AdminUserController {
  private final AdminUserService users;
  private final AdminUserActionService actions;
  private final AdminQaRunService qaRuns;

  @GetMapping
  public UserRowView.Page search(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @RequestParam(required = false) @Nullable String q,
      @RequestParam(required = false) @Nullable AccountStatus status,
      @RequestParam(defaultValue = "0") int page) {
    return users.search(operator, q, status == null ? null : status.name(), page);
  }

  @GetMapping("/{userId}")
  public UserDetailView detail(
      @AuthenticationPrincipal AuthenticatedOperator operator, @PathVariable UUID userId) {
    return users.detail(operator, userId);
  }

  @GetMapping("/{userId}/activity")
  public AdminActivityQuery.Page activity(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable UUID userId,
      @RequestParam(defaultValue = "0") int page) {
    return users.activity(operator, userId, page);
  }

  @PostMapping("/{userId}:revoke-sessions")
  public ActionRequests.RevokeResult revokeSessions(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable UUID userId,
      @RequestBody ActionRequests.RevokeSessions request) {
    return actions.revokeSessions(operator, userId, request.reason());
  }

  @PostMapping("/{userId}:request-deletion")
  public ActionRequests.DeletionResult requestDeletion(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable UUID userId,
      @RequestBody ActionRequests.RequestDeletion request) {
    return actions.requestDeletion(operator, userId, request.reason(), request.confirmNickname());
  }

  @PostMapping("/{userId}:send-weekly-report")
  public ActionRequests.WeeklyReportResult sendWeeklyReport(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable UUID userId,
      @RequestBody ActionRequests.SendWeeklyReport request) {
    return actions.sendWeeklyReport(operator, userId, request.reason());
  }

  @PostMapping("/{userId}:send-test-push")
  public ActionRequests.TestPushResult sendTestPush(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable UUID userId,
      @RequestBody ActionRequests.SendTestPush request) {
    return actions.sendTestPush(operator, userId, request.type(), request.reason());
  }

  @PostMapping("/{userId}:inject-runs")
  public ActionRequests.InjectRunsResult injectRuns(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable UUID userId,
      @RequestBody ActionRequests.InjectRuns request,
      HttpServletRequest http) {
    return qaRuns.injectRuns(operator, userId, request, TraceIds.current(http));
  }

  @PostMapping("/{userId}:complete-first-assessment")
  public ActionRequests.FirstAssessmentResult completeFirstAssessment(
      @AuthenticationPrincipal AuthenticatedOperator operator,
      @PathVariable UUID userId,
      @RequestBody ActionRequests.CompleteFirstAssessment request,
      HttpServletRequest http) {
    return qaRuns.completeFirstAssessment(operator, userId, request, TraceIds.current(http));
  }

  /** contracts/openapi.yaml AccountStatus. 다른 값은 400이다. */
  public enum AccountStatus {
    ACTIVE,
    DELETION_PENDING
  }
}
