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
  private final AccountResetService reset;

  @GetMapping("/profile")
  public ProfileView get(@AuthenticationPrincipal AuthenticatedUser user) {
    return profiles.get(user.userId());
  }

  @PatchMapping("/profile")
  public ProfileView patch(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody ProfilePatchRequest request) {
    return profiles.patch(user.userId(), request);
  }

  @PostMapping("/deletion-challenges")
  @ResponseStatus(HttpStatus.CREATED)
  public DeletionChallenge createDeletionChallenge(
      @AuthenticationPrincipal AuthenticatedUser user) {
    return deletion.createChallenge(user.userId());
  }

  @DeleteMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  public DeletionReceipt delete(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestHeader("X-Deletion-Confirmation") String confirmationToken) {
    return deletion.confirm(user.userId(), confirmationToken);
  }

  /** 기록 초기화 첫 확인(US7). 계정 삭제와 같은 5분짜리 일회성 token이지만 용도가 달라 섞어 쓸 수 없다. */
  @PostMapping("/data-reset-challenges")
  @ResponseStatus(HttpStatus.CREATED)
  public DeletionChallenge createDataResetChallenge(
      @AuthenticationPrincipal AuthenticatedUser user) {
    return reset.createChallenge(user.userId());
  }

  /** 기록 초기화 두 번째 확인(US7). 이 요청의 session family만 남긴다. */
  @PostMapping("/data-reset")
  public DataResetReceipt resetData(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestHeader("X-Reset-Confirmation") String confirmationToken) {
    return reset.confirm(user.userId(), user.sessionId(), confirmationToken);
  }
}
