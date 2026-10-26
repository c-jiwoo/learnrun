package com.learnrun.milestone;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.milestone.MilestoneModels.Batch;
import com.learnrun.milestone.MilestoneModels.Page;
import com.learnrun.run.BatchResult;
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
public class DistanceMilestoneController {
  private final DistanceMilestoneService service;

  @PostMapping("/distance-milestones:sync")
  public BatchResult sync(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestBody Batch batch,
      HttpServletRequest request) {
    return service.sync(user.userId(), batch, TraceIds.current(request));
  }

  @GetMapping("/distance-milestones")
  public Page list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(name = "cursor", required = false) @Nullable String cursor,
      @RequestParam(name = "limit", defaultValue = "100") int limit) {
    return service.page(user.userId(), cursor, limit);
  }
}
