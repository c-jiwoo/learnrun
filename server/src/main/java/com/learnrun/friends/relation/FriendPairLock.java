package com.learnrun.friends.relation;

import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 두 사용자 쌍을 트랜잭션 단위로 잠근다(research R7). 요청 생성·수락·삭제·차단은 모두 먼저 이 잠금을 잡아, 맞요청 두 개가 동시에 들어와도 순서가 정해진다.
 * 잠금 키는 방향과 관계없이 같다. 트랜잭션이 끝나면 PostgreSQL이 풀어 준다.
 */
@Component
@RequiredArgsConstructor
public class FriendPairLock {
  private final JdbcTemplate jdbc;

  /** 이미 열린 트랜잭션 안에서만 부른다. 트랜잭션 밖에서 부르면 잠금이 바로 풀리므로 예외로 막는다. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void lock(UUID one, UUID other) {
    jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> {}, key(one, other));
  }

  static String key(UUID one, UUID other) {
    FriendPair pair = FriendPair.of(one, other);
    return pair.low() + ":" + pair.high();
  }
}
