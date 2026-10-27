package com.learnrun.core.fixtures.prerun

import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onSubscription

/**
 * 005 GPS 대기 테스트용 006 [LocationUpdates]. fix의 정확도·시각을 [emit]으로 넣고 위치 서비스를 [setAvailability]로 켜고 끈다.
 * [fixSubscribers]로 화면을 벗어났을 때 위치 요청이 풀렸는지(구독 0) 본다. 위치 권한은 001 `FakePermissionStateProvider`로 조작한다.
 */
class FakeLocationUpdates(
    initial: LocationAvailability = LocationAvailability.AVAILABLE,
) : LocationUpdates {
    private val fixFlow = MutableSharedFlow<LocationFix>(extraBufferCapacity = 64)
    private val availabilityState = MutableStateFlow(initial)

    val fixSubscribers: StateFlow<Int> = fixFlow.subscriptionCount

    /** 구독자가 없으면 아무도 받지 않으므로 false다. 실제 위치 요청도 구독하지 않으면 값을 받지 않는다. */
    fun emit(fix: LocationFix): Boolean = fixSubscribers.value > 0 && fixFlow.tryEmit(fix)

    fun setAvailability(availability: LocationAvailability) {
        availabilityState.value = availability
    }

    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = fixFlow.onSubscription { onRegistered() }

    override fun availability(): Flow<LocationAvailability> = availabilityState.asStateFlow()

    companion object {
        // 서울시청. 날씨 격자 변환 표본(005 T045)과 같은 위치다.
        const val DEFAULT_LATITUDE = 37.5665
        const val DEFAULT_LONGITUDE = 126.9780

        fun fix(
            accuracyMeters: Double,
            elapsedRealtimeNanos: Long,
            latitude: Double = DEFAULT_LATITUDE,
            longitude: Double = DEFAULT_LONGITUDE,
        ): LocationFix =
            LocationFix(
                elapsedRealtimeNanos = elapsedRealtimeNanos,
                latitude = latitude,
                longitude = longitude,
                altitudeMeters = null,
                accuracyMeters = accuracyMeters,
                speedMps = null,
            )
    }
}
