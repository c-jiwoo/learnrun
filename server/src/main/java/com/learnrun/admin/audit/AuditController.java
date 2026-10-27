package com.learnrun.admin.audit;

import com.learnrun.admin.auth.AdminSecurityConfig;
import com.learnrun.shared.error.ValidationException;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** contracts/openapi.yaml listAuditLogs. 조회 자체는 감사 로그에 남기지 않는다. */
@RestController
@RequestMapping(AdminSecurityConfig.ADMIN_API)
@RequiredArgsConstructor
public class AuditController {
  // 유저 검색과 같은 이유로 깊은 page는 받지 않는다.
  public static final int MAX_PAGE = 10_000;

  private final AdminAuditQuery query;

  @GetMapping("/audit-logs")
  public AdminAuditQuery.Page list(
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate from,
      @RequestParam(required = false) @Nullable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate to,
      @RequestParam(required = false) @Nullable String operator,
      @RequestParam(required = false) @Nullable UUID userId,
      @RequestParam(required = false) @Nullable AuditKind kind,
      @RequestParam(defaultValue = "0") int page) {
    if (page < 0 || page > MAX_PAGE) {
      throw new ValidationException(
          "page는 0 이상 " + MAX_PAGE + " 이하여야 해요.", Map.of("field", "page"));
    }
    if (from != null && to != null && from.isAfter(to)) {
      throw new ValidationException("시작 날짜가 끝 날짜보다 늦어요.", Map.of("field", "from"));
    }
    String email = operator == null || operator.isBlank() ? null : operator.strip();
    return query.find(new AdminAuditQuery.Filter(from, to, email, userId, kind), page);
  }
}
