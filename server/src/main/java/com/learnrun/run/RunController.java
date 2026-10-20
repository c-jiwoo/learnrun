package com.learnrun.run;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class RunController {
  private final RunSyncService syncService;
  private final RunQueryService queryService;

  @PostMapping("/runs:sync")
  public BatchResult sync(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestBody RunBatch batch,
      HttpServletRequest request) {
    return syncService.sync(user.getUserId(), batch, TraceIds.INSTANCE.current(request));
  }

  @GetMapping("/runs")
  public RunPage list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(name = "cursor", required = false) @Nullable String cursor,
      @RequestParam(name = "limit", defaultValue = "100") int limit) {
    return queryService.page(user.getUserId(), cursor, limit);
  }
}
