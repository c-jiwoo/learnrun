package com.learnrun.weight;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.run.BatchResult;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class WeightController {
  private final WeightService service;

  @PostMapping(value = "/weights:sync", consumes = MediaType.APPLICATION_JSON_VALUE)
  public BatchResult sync(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestBody String batch,
      HttpServletRequest request) {
    return service.sync(user.userId(), batch, TraceIds.current(request));
  }

  @GetMapping("/weights")
  public WeightService.WeightPage list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(name = "cursor", required = false) @Nullable String cursor,
      @RequestParam(name = "limit", defaultValue = "100") int limit) {
    return service.page(user.userId(), cursor, limit);
  }
}
