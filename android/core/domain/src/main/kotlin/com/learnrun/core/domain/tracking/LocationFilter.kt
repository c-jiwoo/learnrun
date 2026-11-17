package com.learnrun.core.domain.tracking

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** 위경도 계산. 거리는 haversine, 방위는 북 0 시계방향 [0, 360)이다. */
object Geo {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * asin(sqrt(a))
    }

    fun bearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        val y = sin(dLon) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360) % 360
    }

    fun distanceMeters(
        a: LocationFix,
        b: LocationFix,
    ): Double = distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
}

/**
 * 위치 이상치 필터와 신호 불량 구간(research 4절, FR-007). 1초마다 [tick]을 부르고 위치가 오면 [accept]를 부른다.
 *
 * 1. elapsedRealtime이 직전 점 이하 → 버림
 * 2. 정확도 > 20m → 경로 점으로는 저장하되 거리에서 뺌
 * 3. 직전 채택 점 대비 속도 > 10m/s → 버림
 * 4. 멈춘 상태(위치가 제자리에 머무는 중 포함)이거나 Doppler 속도가 느릴 때 이동량이 정확도 반경 안이면 거리 0(제자리 흔들림)
 *
 * 채택할 점이 10초 넘게 없거나(첫 점 전에는 [begin] 시각부터) 정확도 나쁜 점이 10초 넘게 이어지면 그 시작 시각부터 신호 불량이다.
 * 좋은 점이 연속 3개 들어오면 닫는다. 끊긴 사이 거리는 메우지 않는다.
 */
class LocationFilter(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    sealed interface SignalEvent {
        data class Lost(
            val sinceNanos: Long,
        ) : SignalEvent

        data class Recovered(
            val atNanos: Long,
        ) : SignalEvent
    }

    /** [store]: 경로 점으로 저장할지, [counted]: 거리 계산에 쓴 점인지, [distanceMeters]: 이번 점으로 늘어난 거리. */
    data class Outcome(
        val store: Boolean,
        val counted: Boolean,
        val distanceMeters: Double,
        val event: SignalEvent?,
    )

    private var lastNanos = Long.MIN_VALUE
    private var reference: LocationFix? = null
    private var lastGoodNanos: Long? = null
    private var badSinceNanos: Long? = null
    private var lostSinceNanos: Long? = null
    private var goodStreak = 0
    private var firstGoodAfterLost: Long? = null

    val signalLost: Boolean get() = lostSinceNanos != null

    /** 이어 달리기 뒤 다시 시작한다. 공백 앞 점과의 거리는 잇지 않는다. */
    fun reset() {
        reference = null
        lastGoodNanos = null
        badSinceNanos = null
        lostSinceNanos = null
        goodStreak = 0
        firstGoodAfterLost = null
    }

    /**
     * 기록을 시작하거나 이어 갈 때 부른다. 첫 점이 오기 전에는 [nowNanos]를 마지막 좋은 점처럼 둔다.
     * 그래야 시작 뒤 점이 하나도 오지 않아도 10초가 지나면 그 시각부터 신호 불량을 연다(FR-007).
     */
    fun begin(nowNanos: Long) {
        reset()
        lastGoodNanos = nowNanos
    }

    /** 위치가 오지 않는 동안 신호 불량을 연다. */
    fun tick(nowNanos: Long): SignalEvent? = openLostIfLate(nowNanos)

    /** [stopped]는 멈춤이거나 위치가 제자리에 머무는 중([MotionDetector.holdingStill])인지다. */
    fun accept(
        fix: LocationFix,
        stopped: Boolean = false,
    ): Outcome {
        if (fix.elapsedRealtimeNanos <= lastNanos) return DROPPED
        lastNanos = fix.elapsedRealtimeNanos

        if (fix.accuracyMeters > config.maxAccuracyMeters) {
            badSinceNanos = badSinceNanos ?: fix.elapsedRealtimeNanos
            goodStreak = 0
            firstGoodAfterLost = null
            return Outcome(store = true, counted = false, distanceMeters = 0.0, event = openLostIfLate(fix.elapsedRealtimeNanos))
        }

        val ref = reference
        val lost = signalLost
        if (ref != null && !lost) {
            val seconds = (fix.elapsedRealtimeNanos - ref.elapsedRealtimeNanos) / NANOS_PER_SECOND
            if (seconds > 0 && Geo.distanceMeters(ref, fix) / seconds > config.maxSpeedMps) return DROPPED
        }
        badSinceNanos = null
        lastGoodNanos = fix.elapsedRealtimeNanos

        if (lost) return acceptWhileLost(fix)

        val delta = ref?.let { Geo.distanceMeters(it, fix) } ?: 0.0
        if ((stopped || slow(fix)) && ref != null && delta < fix.accuracyMeters) {
            // 제자리 흔들림. 기준점을 옮기지 않아 잡음이 쌓이지 않게 한다. 아주 천천히 걸으면 정확도를 넘을 때 한꺼번에 센다.
            return Outcome(store = true, counted = true, distanceMeters = 0.0, event = null)
        }
        reference = fix
        return Outcome(store = true, counted = true, distanceMeters = delta, event = null)
    }

    // 걸음이 잡혀 멈춤으로 보지 않아도 Doppler 속도가 멈춤 기준보다 느리면 흔들림으로 본다(T187). 믿을 수 없는 속도로는 판단하지 않는다(T188).
    private fun slow(fix: LocationFix): Boolean = config.reliableSpeedMps(fix)?.let { it < config.stopSpeedKmh / 3.6 } == true

    // 끊긴 뒤 첫 좋은 점은 새 기준점이다. 그 앞 점과의 거리는 메우지 않는다.
    private fun acceptWhileLost(fix: LocationFix): Outcome {
        goodStreak += 1
        val first = firstGoodAfterLost ?: fix.elapsedRealtimeNanos
        firstGoodAfterLost = first
        val ref = reference.takeIf { goodStreak > 1 }
        val delta = ref?.let { Geo.distanceMeters(it, fix) } ?: 0.0
        reference = fix
        if (goodStreak <
            config.signalRecoveredGoodPoints
        ) {
            return Outcome(store = true, counted = true, distanceMeters = delta, event = null)
        }
        lostSinceNanos = null
        goodStreak = 0
        firstGoodAfterLost = null
        return Outcome(store = true, counted = true, distanceMeters = delta, event = SignalEvent.Recovered(first))
    }

    private fun openLostIfLate(nowNanos: Long): SignalEvent? {
        if (signalLost) return null
        val limit = config.signalLostAfterMs * NANOS_PER_MS
        val bad = badSinceNanos
        val good = lastGoodNanos
        val since =
            when {
                bad != null && nowNanos - bad > limit -> bad
                bad == null && good != null && nowNanos - good > limit -> good
                else -> return null
            }
        lostSinceNanos = since
        goodStreak = 0
        firstGoodAfterLost = null
        return SignalEvent.Lost(since)
    }

    private companion object {
        const val NANOS_PER_SECOND = 1_000_000_000.0
        val DROPPED = Outcome(store = false, counted = false, distanceMeters = 0.0, event = null)
    }
}
