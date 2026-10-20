package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.WatchLiveSample
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 엔진에 입력 Flow와 1초 타이머를 잇는다. 모든 엔진 호출은 [dispatcher](한 스레드) 위에서 한다.
 * 화면·알림 명령도 [onEngine]으로 같은 스레드에서 부른다. 종료 저장이 실패하면 백오프로 다시 시도한다(FR-004).
 */
class RunEngineRunner(
    val engine: RunEngine,
    private val locations: LocationUpdates,
    private val fatigueSignals: Flow<FatigueSignal>,
    private val monotonic: MonotonicClock,
    private val dispatcher: CoroutineDispatcher,
    private val pressure: Flow<PressureAltitude> = emptyFlow(),
    private val steps: Flow<StepReading> = emptyFlow(),
    private val watch: Flow<WatchLiveSample> = emptyFlow(),
) {
    private var job: Job? = null

    fun launch(scope: CoroutineScope): Job =
        scope
            .launch(dispatcher) {
                launch { locations.fixes().collect { engine.onLocation(it) } }
                launch { locations.availability().collect { engine.onAvailability(it) } }
                launch { pressure.collect { engine.onPressure(it) } }
                launch { steps.collect { engine.onSteps(it) } }
                launch { watch.collect { engine.onWatch(it) } }
                launch { fatigueSignals.collect { engine.onFatigueSignal(it) } }
                var retry = 0
                while (isActive && !engine.finished) {
                    if (engine.currentState == RunSessionState.FINISHING) {
                        delay(RETRY_DELAYS_MS[retry.coerceAtMost(RETRY_DELAYS_MS.lastIndex)])
                        retry += 1
                        if (engine.retryFinish() is DomainResult.Success) break
                        continue
                    }
                    val wake = engine.nextWakeDelayMs()
                    if (wake != null) {
                        delay(wake)
                        engine.wake()
                    } else {
                        delay(untilNextSecond())
                        engine.tick()
                    }
                }
                coroutineContext.cancelChildren()
            }.also { job = it }

    /** 엔진 스레드에서 [block]을 실행한다. */
    suspend fun <T> onEngine(block: suspend RunEngine.() -> T): T = withContext(dispatcher) { engine.block() }

    fun cancel() {
        job?.cancel()
    }

    // 1초 경계에 맞춰 tick이 밀리지 않게 한다.
    private fun untilNextSecond(): Long {
        val ms = monotonic.elapsedRealtimeNanos() / 1_000_000
        return SECOND_MS - ms % SECOND_MS
    }

    private companion object {
        const val SECOND_MS = 1_000L
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 15_000, 60_000)
    }
}
