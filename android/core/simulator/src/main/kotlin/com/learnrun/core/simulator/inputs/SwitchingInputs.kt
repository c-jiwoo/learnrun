package com.learnrun.core.simulator.inputs

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSample
import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.tracking.WeatherUpdates
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchStartDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile
import java.time.Instant
import java.time.ZoneId

// debug 빌드가 각 입력 port에 바인딩하는 전환형 구현이다. release는 실제 구현을 그대로 바인딩한다.
// Flow는 구독할 때 실제·가상 중 하나를 고르고, 세대가 바뀌면 그 뒤 값을 버린다.

internal fun <T> switching(
    real: () -> Flow<T>,
    simulated: (SimulatedInputs) -> Flow<T>,
): Flow<T> =
    flow {
        val generation = SwitchableTrackingInputs.generation
        val source = SwitchableTrackingInputs.current()?.let(simulated) ?: real()
        emitAll(source.takeWhile { SwitchableTrackingInputs.generation == generation })
    }

class SwitchingLocationUpdates(
    private val real: LocationUpdates,
) : LocationUpdates {
    // 등록 알림은 실제로 구독한 쪽(실제 위치 요청 또는 가상 소스)이 보낸다.
    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
        switching({ real.fixes(onRegistered) }, { it.location.fixes(onRegistered) })

    override fun availability(): Flow<LocationAvailability> = switching({ real.availability() }, { it.location.availability() })
}

class SwitchingMonotonicClock(
    private val real: MonotonicClock,
) : MonotonicClock {
    override fun elapsedRealtimeNanos(): Long = (SwitchableTrackingInputs.current()?.monotonic ?: real).elapsedRealtimeNanos()

    override fun bootCount(): Int = (SwitchableTrackingInputs.current()?.monotonic ?: real).bootCount()
}

class SwitchingClock(
    private val real: Clock,
) : Clock {
    override fun now(): Instant = (SwitchableTrackingInputs.current()?.clock ?: real).now()

    override fun zoneId(): ZoneId = (SwitchableTrackingInputs.current()?.clock ?: real).zoneId()
}

class SwitchingRunWaiter(
    private val real: RunWaiter,
) : RunWaiter {
    override suspend fun delay(ms: Long) = (SwitchableTrackingInputs.current()?.waiter ?: real).delay(ms)

    override suspend fun <T> withTimeoutOrNull(
        ms: Long,
        block: suspend CoroutineScope.() -> T,
    ): T? = (SwitchableTrackingInputs.current()?.waiter ?: real).withTimeoutOrNull(ms, block)
}

class SwitchingStepReadings(
    private val real: StepReadings,
) : StepReadings {
    override val available: Boolean get() = (SwitchableTrackingInputs.current()?.steps ?: real).available

    override fun readings(): Flow<StepReading> = switching({ real.readings() }, { it.steps.readings() })
}

class SwitchingPressureReadings(
    private val real: PressureReadings,
) : PressureReadings {
    override val available: Boolean get() = (SwitchableTrackingInputs.current()?.pressure ?: real).available

    override fun readings(): Flow<PressureAltitude> = switching({ real.readings() }, { it.pressure.readings() })
}

class SwitchingBatteryLevels(
    private val real: BatteryLevels,
) : BatteryLevels {
    override fun levels(): Flow<Int> = switching({ real.levels() }, { it.battery.levels() })
}

class SwitchingWeatherUpdates(
    private val real: WeatherUpdates,
) : WeatherUpdates {
    override fun updates(): Flow<List<WeatherHour>> = switching({ real.updates() }, { it.weather.updates() })
}

/** 013 워치 구현이 없으면 [real]이 null이고 실제 모드에서는 아무것도 내지 않는다. */
class SwitchingWatchLiveData(
    private val real: WatchLiveData?,
) : WatchLiveData {
    override fun samples(runId: RunId): Flow<WatchLiveSample> =
        switching({ real?.samples(runId) ?: emptyFlow() }, { it.watch.samples(runId) })
}

/**
 * 013 워치 시작 확인(T116, SC-009). 실제 워치가 없으면 013은 PHONE으로 바꾼 결정을 돌려주므로, 시뮬레이터가 가상 입력을
 * 설치한 동안만 확인 없이 PHONE_WATCH 그대로 시작하게 한다. 가상 워치 값은 [SwitchingWatchLiveData]가 공급한다.
 * 그동안 abort·reattach는 실제 워치에 보내지 않는다. 평소에는 [real]을 그대로 부른다.
 */
class SwitchingWatchMeasurementStarter(
    private val real: WatchMeasurementStarter,
) : WatchMeasurementStarter {
    override suspend fun confirm(request: RunStartRequest): WatchStartDecision =
        if (SwitchableTrackingInputs.current() != null) WatchStartDecision(request, fellBack = false) else real.confirm(request)

    override suspend fun abort(runId: RunId) {
        if (SwitchableTrackingInputs.current() == null) real.abort(runId)
    }

    override suspend fun reattach(runId: RunId) {
        if (SwitchableTrackingInputs.current() == null) real.reattach(runId)
    }
}

/**
 * 009 DEM 고도 조회(FR-038). 시뮬레이터가 가상 입력을 설치한 동안은 서버 DEM 대신 결과 없음을 돌려줘,
 * 009가 공급한 GPS·기압 고도(시나리오 코스 고도)로 경사 보정 페이스를 계산하게 한다. 평소에는 [real]을 그대로 부른다.
 */
class SwitchingElevationRepository(
    private val real: ElevationRepository,
) : ElevationRepository {
    override suspend fun lookup(samples: List<ElevationSample>): DomainResult<ElevationProfile> =
        if (SwitchableTrackingInputs.current() != null) DomainResult.Failure(DomainError.Unavailable()) else real.lookup(samples)
}
