package com.learnrun.admin.users;

import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.admin.audit.AdminAuditService;
import com.learnrun.admin.audit.AuditKind;
import com.learnrun.admin.auth.AuthenticatedOperator;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ValidationException;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 운영자 유저 조회. 조회와 감사 기록을 한 트랜잭션에 묶는다(016 research R5, spec FR-010·FR-025). */
@Service
@RequiredArgsConstructor
public class AdminUserService {
  public static final int MIN_QUERY_LENGTH = 2;
  // 운영자 화면은 이전·다음 이동만 하므로 이보다 깊은 page는 실수거나 남용이다.
  public static final int MAX_PAGE = 10_000;

  private final AdminUserQuery query;
  private final AdminActivityQuery activity;
  private final AdminAuditService audit;

  /** 검색 사실만 감사 로그에 남기고 검색어는 남기지 않는다. */
  @Transactional
  public UserRowView.Page search(
      AuthenticatedOperator operator, @Nullable String q, @Nullable String status, int page) {
    String trimmed = q == null ? null : q.strip();
    if (trimmed != null && trimmed.isEmpty()) {
      trimmed = null;
    }
    if (trimmed != null && trimmed.length() < MIN_QUERY_LENGTH) {
      throw new ValidationException("검색어를 2자 이상 입력해 주세요.", Map.of("field", "q"));
    }
    if (page < 0 || page > MAX_PAGE) {
      throw new ValidationException(
          "page는 0 이상 " + MAX_PAGE + " 이하여야 해요.", Map.of("field", "page"));
    }
    UserRowView.Page result = query.search(trimmed, status, page);
    audit.record(operator, AuditKind.SEARCH, null, null);
    return result;
  }

  /** 없는 유저는 404이고 실패로 감사 기록을 남긴다. */
  @Transactional
  public UserDetailView detail(AuthenticatedOperator operator, UUID userId) {
    UserDetailView detail =
        query
            .detail(userId)
            .orElseThrow(
                () -> {
                  audit.recordFailure(
                      operator, AuditKind.VIEW_USER, userId, null, AdminErrorCodes.USER_NOT_FOUND);
                  return new ApiException(
                      HttpStatus.NOT_FOUND, AdminErrorCodes.USER_NOT_FOUND, "찾는 유저가 없어요.");
                });
    audit.record(operator, AuditKind.VIEW_USER, userId, null);
    return detail;
  }

  /** 활동 타임라인 한 페이지. 페이지마다 VIEW_ACTIVITY로 남기고, 없는 유저는 404·실패 기록이다(FR-036·FR-037). */
  @Transactional
  public AdminActivityQuery.Page activity(AuthenticatedOperator operator, UUID userId, int page) {
    if (page < 0 || page > MAX_PAGE) {
      throw new ValidationException(
          "page는 0 이상 " + MAX_PAGE + " 이하여야 해요.", Map.of("field", "page"));
    }
    if (!query.exists(userId)) {
      audit.recordFailure(
          operator, AuditKind.VIEW_ACTIVITY, userId, null, AdminErrorCodes.USER_NOT_FOUND);
      throw new ApiException(HttpStatus.NOT_FOUND, AdminErrorCodes.USER_NOT_FOUND, "찾는 유저가 없어요.");
    }
    AdminActivityQuery.Page result = activity.find(userId, page);
    audit.record(operator, AuditKind.VIEW_ACTIVITY, userId, null);
    return result;
  }
}
