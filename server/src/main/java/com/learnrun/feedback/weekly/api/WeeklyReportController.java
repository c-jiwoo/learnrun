package com.learnrun.feedback.weekly.api;

import com.learnrun.auth.AuthenticatedUser;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 018 주간 리포트 앱 endpoint(contracts/openapi.yaml). 응답에 입력 요약을 넣지 않는다. 조회는 생성을 일으키지 않는다. */
@RestController
@RequestMapping("/api/v1/me/weekly-reports")
@RequiredArgsConstructor
public class WeeklyReportController {
  private final WeeklyReportQueryService queries;
  private final WeeklyReportReadService reads;

  @GetMapping
  public WeeklyReportQueryService.WeeklyReportPage list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(name = "cursor", required = false) @Nullable String cursor,
      @RequestParam(name = "limit", defaultValue = "100") int limit) {
    return queries.page(user.userId(), cursor, limit);
  }

  @GetMapping("/{weekStart}")
  public WeeklyReportView get(
      @AuthenticationPrincipal AuthenticatedUser user,
      @PathVariable("weekStart") LocalDate weekStart) {
    return queries.get(user.userId(), weekStart);
  }

  @PutMapping("/{weekStart}/read")
  public WeeklyReportView read(
      @AuthenticationPrincipal AuthenticatedUser user,
      @PathVariable("weekStart") LocalDate weekStart,
      @RequestBody WeeklyReportReadService.ReadPut input) {
    return reads.markRead(user.userId(), weekStart, input);
  }
}
