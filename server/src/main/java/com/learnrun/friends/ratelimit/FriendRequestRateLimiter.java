package com.learnrun.friends.ratelimit;

import com.learnrun.auth.RateLimitedException;
import com.learnrun.friends.FriendsProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 친구 요청 남용 방지(research R12). 요청 생성은 {@code friend_requests.created_at}으로 사용자별 기간 안 건수를 세고, 없는 코드
 * 조회는 서버 메모리의 사용자별 sliding window로 센다. 넘으면 001 {@code 429 RATE_LIMITED}와 {@code Retry-After}다. 서버 한
 * 대 메모리라 재배포로 초기화돼도 손해가 작다(auth {@code ChallengeRateLimiter}와 같은 취지).
 */
@Component
public class FriendRequestRateLimiter {
  private static final int MAX_KEYS = 10_000;

  private final JdbcTemplate jdbc;
  private final FriendsProperties properties;
  private final Clock clock;
  private final ConcurrentHashMap<UUID, Deque<Instant>> misses = new ConcurrentHashMap<>();

  public FriendRequestRateLimiter(JdbcTemplate jdbc, FriendsProperties properties, Clock clock) {
    this.jdbc = jdbc;
    this.properties = properties;
    this.clock = clock;
  }

  /** 기간 안에 만든 요청이 한도에 닿았으면 {@link RateLimitedException}. 쌍 잠금 안에서 insert 직전에 부른다. */
  public void checkRequestQuota(UUID userId) {
    Instant now = clock.instant();
    FriendsProperties.RequestRate rate = properties.requestRate();
    Instant since = now.minus(rate.window());
    var row =
        jdbc.queryForMap(
            """
            SELECT count(*) AS created, min(created_at) AS oldest FROM friend_requests
            WHERE requester_id = ? AND created_at > ?""",
            userId,
            since.atOffset(ZoneOffset.UTC));
    long created = ((Number) row.get("created")).longValue();
    if (created >= rate.limit()) {
      Instant oldest = toInstant(row.get("oldest"));
      throw new RateLimitedException(retryAfter(oldest.plus(rate.window()), now));
    }
  }

  /** 없는 코드 조회가 한도에 닿은 사용자는 코드를 더 찾지 못한다. 코드 조회 전에 부른다. */
  public void checkCodeLookup(UUID userId) {
    Instant now = clock.instant();
    FriendsProperties.CodeMissRate rate = properties.codeMissRate();
    Deque<Instant> window = misses.get(userId);
    if (window == null) {
      return;
    }
    Instant oldest;
    synchronized (window) {
      prune(window, now.minus(rate.window()));
      if (window.size() < rate.limit()) {
        return;
      }
      oldest = window.peekFirst();
    }
    throw new RateLimitedException(retryAfter(oldest.plus(rate.window()), now));
  }

  /** 없는 코드를 조회했다. */
  public void recordCodeMiss(UUID userId) {
    Instant now = clock.instant();
    if (misses.size() > MAX_KEYS) {
      Instant since = now.minus(properties.codeMissRate().window());
      misses
          .values()
          .removeIf(
              window -> {
                synchronized (window) {
                  prune(window, since);
                  return window.isEmpty();
                }
              });
    }
    Deque<Instant> window = misses.computeIfAbsent(userId, ignored -> new ArrayDeque<>());
    synchronized (window) {
      window.addLast(now);
    }
  }

  /** 테스트끼리 상태를 나누지 않게 비운다. */
  public void clear() {
    misses.clear();
  }

  private static void prune(Deque<Instant> window, Instant since) {
    while (!window.isEmpty() && !window.peekFirst().isAfter(since)) {
      window.removeFirst();
    }
  }

  // 1초 단위로 올려 잡는다. 이미 지났으면 1초.
  private static Duration retryAfter(Instant availableAt, Instant now) {
    long seconds = (long) Math.ceil(Duration.between(now, availableAt).toMillis() / 1000.0);
    return Duration.ofSeconds(Math.max(1, seconds));
  }

  private static Instant toInstant(Object value) {
    if (value instanceof Timestamp timestamp) {
      return timestamp.toInstant();
    }
    if (value instanceof java.time.OffsetDateTime offset) {
      return offset.toInstant();
    }
    throw new IllegalStateException("시각을 읽지 못했다: " + value);
  }
}
