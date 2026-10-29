package com.learnrun.friends.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.friends.code.FriendCodeService;
import com.learnrun.friends.code.FriendCodeService.FriendCode;
import com.learnrun.friends.relation.FriendViews.Friend;
import com.learnrun.friends.relation.FriendViews.FriendRequestItem;
import com.learnrun.friends.relation.FriendshipService;
import com.learnrun.friends.request.FriendRequestService;
import com.learnrun.friends.request.FriendRequestService.SendResult;
import com.learnrun.friends.request.FriendRequestService.Source;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.json.Required;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 친구 화면·코드·요청·삭제(T031, contracts/openapi.yaml). 쓰기는 모두 온라인 전용이고 같은 요청을 다시 보내도 결과가 같다(재수락 200, 없는 친구
 * 삭제 204). 오류 code는 research R8 표({@link FriendErrorCodes})와 001 공통 code만 쓴다.
 */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class FriendsController {
  private final FriendshipService friendships;
  private final FriendCodeService codes;
  private final FriendRequestService requests;

  @GetMapping("/friends")
  public FriendshipService.Home home(@AuthenticationPrincipal AuthenticatedUser user) {
    return friendships.home(user.userId());
  }

  @PostMapping("/friend-code:reissue")
  public FriendCode reissue(@AuthenticationPrincipal AuthenticatedUser user) {
    return codes.reissue(user.userId());
  }

  @PostMapping("/friend-requests")
  @ResponseStatus(HttpStatus.CREATED)
  public RequestResult send(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody RequestCreate body) {
    SendResult result = requests.send(user.userId(), body.code(), source(body.source()));
    return result.becameFriends()
        ? new RequestResult("BECAME_FRIENDS", null, result.friend())
        : new RequestResult("REQUESTED", result.request(), null);
  }

  @PostMapping("/friend-requests/{requestId:[0-9a-fA-F-]{36}}:accept")
  public Friend accept(
      @AuthenticationPrincipal AuthenticatedUser user, @PathVariable("requestId") UUID requestId) {
    return requests.accept(user.userId(), requestId);
  }

  @PostMapping("/friend-requests/{requestId:[0-9a-fA-F-]{36}}:reject")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void reject(
      @AuthenticationPrincipal AuthenticatedUser user, @PathVariable("requestId") UUID requestId) {
    requests.reject(user.userId(), requestId);
  }

  @DeleteMapping("/friends/{peerId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void remove(
      @AuthenticationPrincipal AuthenticatedUser user, @PathVariable("peerId") UUID peerId) {
    friendships.remove(user.userId(), peerId);
  }

  private static Source source(@Nullable String value) {
    if (value == null) {
      return Source.MANUAL;
    }
    try {
      return Source.valueOf(value);
    } catch (IllegalArgumentException e) {
      throw new ApiException(
          HttpStatus.BAD_REQUEST,
          ErrorCodes.VALIDATION_FAILED,
          "요청 값 형식이 맞지 않아요.",
          Map.of("field", "source"));
    }
  }

  /** {@code code}는 공백·하이픈·소문자를 서버가 정규화한다. {@code source}는 SC-001 측정용이다. */
  public record RequestCreate(@Required String code, @Nullable String source) {}

  /** {@code result}에 따라 {@code request}나 {@code friend} 하나만 담는다. */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  public record RequestResult(
      String result, @Nullable FriendRequestItem request, @Nullable Friend friend) {}
}
