package com.learnrun.onboarding;

import com.learnrun.auth.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class OnboardingController {
  private final OnboardingProgressService progresses;

  @GetMapping("/onboarding")
  public OnboardingProgressView get(@AuthenticationPrincipal AuthenticatedUser user) {
    return progresses.get(user.userId());
  }

  @PutMapping("/onboarding")
  public OnboardingProgressView put(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestBody OnboardingProgressMutation mutation) {
    return progresses.put(user.userId(), mutation);
  }
}
