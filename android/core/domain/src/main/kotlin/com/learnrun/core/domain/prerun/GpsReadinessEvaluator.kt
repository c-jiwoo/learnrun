package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix

/**
 * 화면의 GPS 탐색 한 번을 판정한다(research §1). 호출은 직렬화하고 화면 재진입 때 [reset]한다.
 * fix가 오지 않아도 단조 시각으로 주기 호출해야 캐시 만료·유예·60초 안내 전환을 감지한다.
 * 위치 요청과 화면 수명 관리는 이 타입이 맡지 않는다. 임계값은 검증 전 초안인 [PreRunConfig]를 쓴다.
 */
class GpsReadinessEvaluator {
    private var status = GpsStatus.SEARCHING
    private var searchingSince: Long? = null
    private var outsideSince: Long? = null
    private var previousNow: Long? = null

    /** 시각 단위는 elapsedRealtime 나노초다. 권한·서비스 해제는 READY 유예 없이 즉시 반영한다. */
    fun evaluate(
        nowElapsedRealtimeNanos: Long,
        fix: LocationFix?,
        permission: LocationPermission,
        availability: LocationAvailability,
        mode: RunMode,
    ): GpsStatus {
        require(nowElapsedRealtimeNanos >= 0) { "단조 시각은 음수일 수 없습니다" }
        val now = nowElapsedRealtimeNanos
        if (previousNow?.let { now < it } == true) reset()
        previousNow = now
        val blocked =
            when {
                mode == RunMode.WATCH -> GpsStatus.NOT_USED
                permission == LocationPermission.NONE -> GpsStatus.PERMISSION_REQUIRED
                availability == LocationAvailability.OFF -> GpsStatus.LOCATION_OFF
                else -> null
            }
        if (blocked != null) {
            searchingSince = null
            outsideSince = null
            status = blocked
            return status
        }
        val fresh =
            fix != null && fix.elapsedRealtimeNanos >= 0 && fix.elapsedRealtimeNanos <= now &&
                now - fix.elapsedRealtimeNanos <= PreRunConfig.GPS_FIX_MAX_AGE_MS * NANOS_PER_MS
        if (fresh && fix != null && fix.accuracyMeters.isFinite() && fix.accuracyMeters in 0.0..PreRunConfig.GPS_READY_ACCURACY_M) {
            status = GpsStatus.READY
            outsideSince = null
            searchingSince = null
            return status
        }
        if (status == GpsStatus.READY) {
            val outside = outsideSince ?: now.also { outsideSince = it }
            if (now - outside <= PreRunConfig.GPS_READY_GRACE_MS * NANOS_PER_MS) return GpsStatus.READY
        }
        outsideSince = null
        val searching = searchingSince ?: now.also { searchingSince = it }
        status = if (now - searching >= PreRunConfig.GPS_SLOW_AFTER_MS * NANOS_PER_MS) GpsStatus.SLOW else GpsStatus.SEARCHING
        return status
    }

    fun reset() {
        status = GpsStatus.SEARCHING
        searchingSince = null
        outsideSince = null
        previousNow = null
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
