package com.learnrun.profile;

import com.learnrun.auth.AuthenticatedUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class ProfileController {
  private final ProfileService profiles;
  private final AccountDeletionService deletion;

  @GetMapping("/profile")
  public ProfileView get(@AuthenticationPrincipal AuthenticatedUser user) {
    return profiles.get(user.getUserId());
  }

  @PatchMapping("/profile")
  public ProfileView patch(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody ProfilePatchRequest request) {
    return profiles.patch(user.getUserId(), request);
  }

  @PostMapping("/deletion-challenges")
  @ResponseStatus(HttpStatus.CREATED)
  public DeletionChallenge createDeletionChallenge(
      @AuthenticationPrincipal AuthenticatedUser user) {
    return deletion.createChallenge(user.getUserId());
  }

  @DeleteMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  public DeletionReceipt delete(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestHeader("X-Deletion-Confirmation") String confirmationToken) {
    return deletion.confirm(user.getUserId(), confirmationToken);
  }
}
