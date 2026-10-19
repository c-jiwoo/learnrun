package com.learnrun.auth

import com.learnrun.shared.error.ApiException
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.min

class RateLimitedException(
    val retryAfter: Duration,
) : ApiException(HttpStatus.TOO_MANY_REQUESTS, AuthErrorCodes.RATE_LIMITED, "요청이 너무 많아요. 잠시 뒤 다시 시도해 주세요.")

/**
 * 인증 없이 부르는 `POST /auth/challenges`의 발급 횟수를 주소별 토큰 버킷으로 막는다.
 * 서버 한 대 메모리에만 두는 간단한 제한이다. 여러 대로 늘리거나 프록시 뒤에 두면 공용 저장소·실제 client 주소로 바꾼다.
 */
@Component
class ChallengeRateLimiter(
    private val clock: Clock,
    @Value("\${learnrun.auth.challenge-rate-limit.capacity:$DEFAULT_CAPACITY}") private val capacity: Int,
    @Value("\${learnrun.auth.challenge-rate-limit.refill-per-minute:$DEFAULT_REFILL_PER_MINUTE}") private val refillPerMinute: Int,
) {
    private class Bucket(
        var tokens: Double,
        var updatedAtMillis: Long,
    )

    private val buckets = ConcurrentHashMap<String, Bucket>()
    private val refillPerMilli = refillPerMinute / MILLIS_PER_MINUTE

    /** 토큰이 없으면 [RateLimitedException]. */
    fun acquire(key: String) {
        val now = clock.millis()
        if (buckets.size > MAX_KEYS) evictFull(now)
        var waitMillis = 0L
        buckets.compute(key) { _, current ->
            val bucket = current ?: Bucket(capacity.toDouble(), now)
            refill(bucket, now)
            if (bucket.tokens >= 1) {
                bucket.tokens -= 1
            } else {
                waitMillis = ceil((1 - bucket.tokens) / refillPerMilli).toLong()
            }
            bucket
        }
        if (waitMillis > 0) throw RateLimitedException(Duration.ofSeconds(ceil(waitMillis / MILLIS_PER_SECOND).toLong()))
    }

    /** 테스트끼리 상태를 나누지 않게 비운다. */
    fun clear() = buckets.clear()

    private fun refill(
        bucket: Bucket,
        now: Long,
    ) {
        val elapsed = (now - bucket.updatedAtMillis).coerceAtLeast(0)
        bucket.tokens = min(capacity.toDouble(), bucket.tokens + elapsed * refillPerMilli)
        bucket.updatedAtMillis = now
    }

    // 다 찬 버킷은 새로 만든 것과 같으니 지워도 된다. 주소를 바꿔 가며 부르는 경우 메모리가 끝없이 늘지 않게 한다.
    private fun evictFull(now: Long) {
        buckets.keys.forEach { key ->
            buckets.computeIfPresent(key) { _, bucket ->
                refill(bucket, now)
                bucket.takeIf { it.tokens < capacity }
            }
        }
    }

    companion object {
        const val DEFAULT_CAPACITY = 10
        const val DEFAULT_REFILL_PER_MINUTE = 10
        private const val MAX_KEYS = 10_000
        private const val MILLIS_PER_MINUTE = 60_000.0
        private const val MILLIS_PER_SECOND = 1_000.0
    }
}
