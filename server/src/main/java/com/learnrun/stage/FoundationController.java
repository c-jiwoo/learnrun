package com.learnrun.stage;

import com.learnrun.auth.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class FoundationController {
  private final FoundationSyncService service;

  @GetMapping("/foundation")
  public FoundationState get(@AuthenticationPrincipal AuthenticatedUser user) {
    return service.get(user.userId());
  }

  @PostMapping("/foundation:sync")
  public FoundationState sync(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody FoundationMutation mutation) {
    return service.sync(user.userId(), mutation);
  }
}
