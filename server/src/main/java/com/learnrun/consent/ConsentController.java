package com.learnrun.consent;

import com.learnrun.auth.AuthenticatedUser;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me/consents")
@RequiredArgsConstructor
public class ConsentController {
  private final ConsentService service;

  @GetMapping
  public ConsentView view(@AuthenticationPrincipal AuthenticatedUser user) {
    return service.view(user.getUserId());
  }

  // 같은 mutationId 재전송도 원래 응답과 같은 201이다.
  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public ConsentRecord record(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody ConsentCreate request) {
    return service.record(user.getUserId(), request);
  }

  @PostMapping("/{consentId}/withdraw")
  public ConsentRecord withdraw(
      @AuthenticationPrincipal AuthenticatedUser user,
      @PathVariable UUID consentId,
      @RequestBody ConsentWithdraw request) {
    return service.withdraw(user.getUserId(), consentId, request);
  }
}
