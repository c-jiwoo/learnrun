package com.learnrun.stage.ladder;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.run.BatchResult;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class StageLadderController {
  private final StageLadderService service;

  @GetMapping("/stage-ladders")
  public StageLadderService.Response list(@AuthenticationPrincipal AuthenticatedUser user) {
    return service.list(user.userId());
  }

  @PostMapping("/stage-ladders:sync")
  public BatchResult sync(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestBody StageLadderService.Request body,
      HttpServletRequest request) {
    return service.sync(user.userId(), body, TraceIds.current(request));
  }
}
