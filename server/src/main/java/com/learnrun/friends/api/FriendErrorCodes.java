package com.learnrun.friends.api;

/**
 * 014 친구 오류 code(research R8, contracts/openapi.yaml). Android {@code FriendErrorCodes}·{@code
 * FakeFriendsApi}와 같은 이름을 쓴다. 거절·차단은 보낸 사람이 구분할 수 없도록 이 표 밖의 code를 내지 않는다.
 */
public final class FriendErrorCodes {
  /** 404. 없거나 무효가 된 코드, 삭제 대기 계정의 코드. */
  public static final String FRIEND_CODE_NOT_FOUND = "FRIEND_CODE_NOT_FOUND";

  /** 422. 내 코드를 입력했다. */
  public static final String OWN_FRIEND_CODE = "OWN_FRIEND_CODE";

  /** 409. 이미 친구다. */
  public static final String ALREADY_FRIENDS = "ALREADY_FRIENDS";

  /** 409. 같은 상대에게 보낸 요청이 대기 중이거나, 거절됐지만 만료 전이다. */
  public static final String FRIEND_REQUEST_ALREADY_SENT = "FRIEND_REQUEST_ALREADY_SENT";

  /** 422. 내가 상대를 차단했다. */
  public static final String PEER_BLOCKED_BY_ME = "PEER_BLOCKED_BY_ME";

  /** 403. 상대가 나를 차단했다(만료 전 요청 없음). 차단이라는 사실은 알리지 않는다. */
  public static final String FRIEND_REQUEST_NOT_ALLOWED = "FRIEND_REQUEST_NOT_ALLOWED";

  /** 409. 내 친구 수가 상한이다. details.limit. */
  public static final String FRIEND_LIMIT_REACHED = "FRIEND_LIMIT_REACHED";

  /** 409. 상대 친구 수가 상한이다. 요청은 대기 상태로 남는다. */
  public static final String PEER_FRIEND_LIMIT_REACHED = "PEER_FRIEND_LIMIT_REACHED";

  /** 404. 내가 받은 요청이 아니거나 만료·취소됐다. */
  public static final String FRIEND_REQUEST_NOT_FOUND = "FRIEND_REQUEST_NOT_FOUND";

  private FriendErrorCodes() {}
}
