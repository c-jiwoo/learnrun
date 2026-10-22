package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.WatchLiveSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 엔진에 입력 Flow와 1초 타이머를 잇는다. 모든 엔진 호출은 [dispatcher](한 스레드) 위에서 한다.
 * 화면·알림 명령도 [onEngine]으로 같은 스레드에서 부른다. 종료 저장이 실패하면 백오프로 다시 시도한다(FR-004).
 * 입력 Flow의 예외는 여기서 받는다. 위치 구독이 끊기면 사유를 남겨 닫고, 다른 입력은 끊겨도 기록을 이어 간다.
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
    // 1초 tick·wake·종료 저장 재시도 대기. 운영은 실제 시간, 015 시뮬레이터는 가상 시간을 넣는다.
    private val waiter: RunWaiter = RunWaiter.REAL,
    private val weather: Flow<List<WeatherHour>> = emptyFlow(),
) {
    private var job: Job? = null

    fun launch(scope: CoroutineScope): Job =
        scope
            .launch(dispatcher) {
                // 위치 구독이 끊기면(권한 회수 SecurityException 등) 기록을 멈추고 사유를 남긴다(FR-008).
                launch {
                    locations
                        .fixes()
                        .catch { error -> engine.finish(lostLocationReason(error)) }
                        .collect { engine.onLocation(it) }
                }
                // 보조 입력은 끊겨도 기록을 이어 간다. 그 입력만 더 받지 않는다.
                launch { locations.availability().catch { }.collect { engine.onAvailability(it) } }
                launch { pressure.catch { }.collect { engine.onPressure(it) } }
                launch { steps.catch { }.collect { engine.onSteps(it) } }
                launch { watch.catch { }.collect { engine.onWatch(it) } }
                launch { weather.catch { }.collect { engine.onWeather(it) } }
                launch { fatigueSignals.catch { }.collect { engine.onFatigueSignal(it) } }
                var retry = 0
                while (isActive && !engine.finished) {
                    if (engine.currentState == RunSessionState.FINISHING) {
                        waiter.delay(RETRY_DELAYS_MS[retry.coerceAtMost(RETRY_DELAYS_MS.lastIndex)])
                        retry += 1
                        // 기다리는 사이 진행 중이던 finish가 확정했을 수 있다.
                        if (engine.finished || engine.retryFinish() is DomainResult.Success) break
                        continue
                    }
                    // tick 한 번이 실패해도(정책 오류 등) 다음 초에 다시 돈다. 기록 전체를 멈추지 않는다.
                    runCatchingNonCancel {
                        val wake = engine.nextWakeDelayMs()
                        if (wake != null) {
                            waiter.delay(wake)
                            engine.wake()
                        } else {
                            waiter.delay(untilNextSecond())
                            engine.tick()
                        }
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

    private fun lostLocationReason(error: Throwable): FinishReason =
        if (error is SecurityException) FinishReason.PERMISSION_REVOKED else FinishReason.LOCATION_OFF

    private suspend fun runCatchingNonCancel(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Unit
        }
    }

    private companion object {
        const val SECOND_MS = 1_000L
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 15_000, 60_000)
    }
}
