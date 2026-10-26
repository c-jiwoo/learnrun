package com.learnrun.friends.relation;

import java.util.UUID;

/**
 * 순서를 정한 두 사용자 쌍. {@code friendships}의 {@code user_a < user_b}(V27)와 같은 순서여야 한다.
 *
 * <p>{@link UUID#compareTo}는 부호 있는 long으로 비교해 PostgreSQL uuid 순서(바이트 사전순)와 다를 수 있다. 소문자 표준 문자열의
 * 사전순은 바이트 순서와 같으므로 문자열로 비교한다.
 */
public record FriendPair(UUID low, UUID high) {
  public FriendPair {
    if (compare(low, high) >= 0) {
      throw new IllegalArgumentException("low < high여야 한다: " + low + ", " + high);
    }
  }

  /** 방향과 관계없이 같은 쌍을 돌려준다. 같은 사용자 둘은 쌍이 아니다. */
  public static FriendPair of(UUID one, UUID other) {
    int order = compare(one, other);
    if (order == 0) {
      throw new IllegalArgumentException("자기 자신과는 쌍이 될 수 없다: " + one);
    }
    return order < 0 ? new FriendPair(one, other) : new FriendPair(other, one);
  }

  /** {@code me}가 아닌 쪽. */
  public UUID other(UUID me) {
    if (me.equals(low)) {
      return high;
    }
    if (me.equals(high)) {
      return low;
    }
    throw new IllegalArgumentException("쌍에 없는 사용자: " + me);
  }

  /** PostgreSQL uuid 비교와 같은 순서. */
  static int compare(UUID one, UUID other) {
    return one.toString().compareTo(other.toString());
  }
}
