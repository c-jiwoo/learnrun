package com.learnrun.auth;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 인증 없이 부르는 {@code POST /auth/challenges}의 발급 횟수를 주소별 토큰 버킷으로 막는다. 서버 한 대 메모리에만 두는 간단한 제한이다. 여러 대로
 * 늘리면 공용 저장소로 바꾼다. 주소는 {@code server.forward-headers-strategy: native}가 nginx의 X-Forwarded-For에서 고른
 * 실제 client 주소다(application.yml).
 */
@Component
public class ChallengeRateLimiter {
  public static final int DEFAULT_CAPACITY = 10;
  public static final int DEFAULT_REFILL_PER_MINUTE = 10;
  private static final int MAX_KEYS = 10_000;
  private static final double MILLIS_PER_MINUTE = 60_000.0;
  private static final double MILLIS_PER_SECOND = 1_000.0;

  private static final class Bucket {
    private double tokens;
    private long updatedAtMillis;

    private Bucket(double tokens, long updatedAtMillis) {
      this.tokens = tokens;
      this.updatedAtMillis = updatedAtMillis;
    }
  }

  private final Clock clock;
  private final int capacity;
  private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();
  private final double refillPerMilli;

  public ChallengeRateLimiter(
      Clock clock,
      @Value("${learnrun.auth.challenge-rate-limit.capacity:" + DEFAULT_CAPACITY + "}")
          int capacity,
      @Value(
              "${learnrun.auth.challenge-rate-limit.refill-per-minute:"
                  + DEFAULT_REFILL_PER_MINUTE
                  + "}")
          int refillPerMinute) {
    this.clock = clock;
    this.capacity = capacity;
    this.refillPerMilli = refillPerMinute / MILLIS_PER_MINUTE;
  }

  /** 토큰이 없으면 {@link RateLimitedException}. */
  public void acquire(String key) {
    long now = clock.millis();
    if (buckets.size() > MAX_KEYS) {
      evictFull(now);
    }
    long[] waitMillis = {0L};
    buckets.compute(
        key,
        (ignored, current) -> {
          Bucket bucket = current != null ? current : new Bucket(capacity, now);
          refill(bucket, now);
          if (bucket.tokens >= 1) {
            bucket.tokens -= 1;
          } else {
            waitMillis[0] = (long) Math.ceil((1 - bucket.tokens) / refillPerMilli);
          }
          return bucket;
        });
    if (waitMillis[0] > 0) {
      throw new RateLimitedException(
          Duration.ofSeconds((long) Math.ceil(waitMillis[0] / MILLIS_PER_SECOND)));
    }
  }

  /** 테스트끼리 상태를 나누지 않게 비운다. */
  public void clear() {
    buckets.clear();
  }

  private void refill(Bucket bucket, long now) {
    long elapsed = Math.max(now - bucket.updatedAtMillis, 0);
    bucket.tokens = Math.min(capacity, bucket.tokens + elapsed * refillPerMilli);
    bucket.updatedAtMillis = now;
  }

  // 다 찬 버킷은 새로 만든 것과 같으니 지워도 된다. 주소를 바꿔 가며 부르는 경우 메모리가 끝없이 늘지 않게 한다.
  private void evictFull(long now) {
    for (String key : buckets.keySet()) {
      buckets.computeIfPresent(
          key,
          (ignored, bucket) -> {
            refill(bucket, now);
            return bucket.tokens < capacity ? bucket : null;
          });
    }
  }
}
