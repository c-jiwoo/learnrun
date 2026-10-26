package com.learnrun.core.simulator.inputs

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.tracking.BatteryLevels
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureReadings
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReadings
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WeatherUpdates
import java.util.concurrent.atomic.AtomicLong

/** 시뮬레이터 실행 동안 실제 센서·시계 대신 쓰는 입력 묶음(015 research 2절). */
class SimulatedInputs(
    val location: LocationUpdates,
    val monotonic: MonotonicClock,
    val clock: Clock,
    val waiter: RunWaiter,
    val steps: StepReadings,
    val pressure: PressureReadings,
    val battery: BatteryLevels,
    val weather: WeatherUpdates,
    val watch: WatchLiveData,
)

/**
 * debug 빌드의 입력 전환 지점. 설치한 동안은 모든 입력을 [SimulatedInputs]에서, 아니면 실제 구현에서 받는다.
 * 한 실행에 실제·가상 입력이 섞이지 않게 설치·해제마다 세대를 올리고, 구독 때의 세대가 아니면 늦게 온 값을 버린다(FR-005).
 * 달리기가 진행 중일 때 바꾸지 않는 것은 시뮬레이터 세션이 지킨다.
 */
object SwitchableTrackingInputs {
    private val generationCounter = AtomicLong(0)

    @Volatile
    private var installed: SimulatedInputs? = null

    val generation: Long get() = generationCounter.get()

    fun current(): SimulatedInputs? = installed

    /** 가상 입력으로 바꾸고 새 세대를 돌려준다. 이미 설치돼 있으면 먼저 [clear]해야 한다. */
    @Synchronized
    fun install(inputs: SimulatedInputs): Long {
        check(installed == null) { "simulated inputs already installed" }
        installed = inputs
        return generationCounter.incrementAndGet()
    }

    /** 실제 입력으로 되돌린다. 가상 입력 구독은 다음 값부터 끊긴다. */
    @Synchronized
    fun clear() {
        if (installed == null) return
        installed = null
        generationCounter.incrementAndGet()
    }
}
