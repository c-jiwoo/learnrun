package com.learnrun.admin.users;

import com.learnrun.admin.auth.AdminSecurityConfig;
import com.learnrun.admin.auth.AuthenticatedOperator;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** contracts/openapi.yaml searchUsers·getUserDetail. */
@RestController
@RequestMapping(AdminSecurityConfig.ADMIN_API + "/users")
@RequiredArgsConstructor
public class AdminUserController {
  private final AdminUserService users;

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

  /** contracts/openapi.yaml AccountStatus. 다른 값은 400이다. */
  public enum AccountStatus {
    ACTIVE,
    DELETION_PENDING
  }
}
