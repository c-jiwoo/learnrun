package com.learnrun.stage.weekly;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.run.BatchResult;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class WeeklyRunGuideController {
  private final WeeklyRunGuideService service;

  @GetMapping("/weekly-run-guides")
  public WeeklyRunGuideService.Response list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return service.list(user.userId(), from, to);
  }

  @PostMapping("/weekly-run-guides:sync")
  public BatchResult sync(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestBody WeeklyRunGuideService.Request body,
      HttpServletRequest request) {
    return service.sync(user.userId(), body, TraceIds.current(request));
  }
}
