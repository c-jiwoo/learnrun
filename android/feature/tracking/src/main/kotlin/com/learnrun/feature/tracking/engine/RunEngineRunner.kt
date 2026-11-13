package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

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
    private val watchStatus: Flow<WatchStatus> = emptyFlow(),
) {
    private var job: Job? = null
    private val locationRegistered = CompletableDeferred<Boolean>()
    private var locationSubscriptionEnded = false
    private var locationAvailability: LocationAvailability? = null

    fun launch(scope: CoroutineScope): Job =
        scope
            .launch(dispatcher) {
                // 위치 구독이 끊기면(권한 회수 SecurityException 등) 기록을 멈추고 사유를 남긴다(FR-008).
                launch {
                    locations
                        .fixes { locationRegistered.complete(true) }
                        .catch { error ->
                            locationRegistered.complete(false)
                            if (engine.currentState != RunSessionState.PREPARING) {
                                engine.finish(lostLocationReason(error))
                            }
                        }.collect {
                            if (engine.currentState != RunSessionState.PREPARING) engine.onLocation(it)
                        }
                    // 등록 신호 없이 정상 종료된 소스도 시작 성공으로 취급하지 않는다.
                    locationSubscriptionEnded = true
                    locationRegistered.complete(false)
                }
                // 보조 입력은 끊겨도 기록을 이어 간다. 그 입력만 더 받지 않는다.
                launch {
                    locations.availability().catch { }.collect {
                        locationAvailability = it
                        if (engine.currentState != RunSessionState.PREPARING) engine.onAvailability(it)
                    }
                }
                launch { pressure.catch { }.collect { engine.onPressure(it) } }
                launch { steps.catch { }.collect { engine.onSteps(it) } }
                launch { watch.catch { }.collect { engine.onWatch(it) } }
                launch { watchStatus.catch { }.collect { engine.onWatchStatus(it) } }
                launch { weather.catch { }.collect { engine.onWeather(it) } }
                launch { fatigueSignals.catch { }.collect { engine.onFatigueSignal(it) } }
                // 센서·tick과 같은 직렬 dispatcher를 상속한다. 요청 연결 전 동기 결과는 엔진에서 잠시 보관한다.
                launch { engine.guidanceResults.collect { engine.onGuidanceResult(it) } }
                var retry = 0
                while (isActive && !engine.finished) {
                    if (engine.currentState == RunSessionState.PREPARING) {
                        delay(SECOND_MS)
                        continue
                    }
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
            }.also {
                job = it
                it.invokeOnCompletion { locationRegistered.complete(false) }
            }

    /** 005의 준비 GPS를 해제할 수 있도록 실제 등록을 확인한 뒤에만 Started를 발행한다. */
    internal suspend fun beginAfterLocationRegistered(): DomainResult<Unit> {
        try {
            val registered = awaitLocationRegistered()
            return onEngine {
                if (registered && !locationSubscriptionEnded && locationAvailability != LocationAvailability.OFF &&
                    job?.isActive == true && !finished && currentState == RunSessionState.PREPARING
                ) {
                    begin()
                    DomainResult.Success(Unit)
                } else {
                    finish(FinishReason.START_FAILED)
                    validationFailure(RunSessionControllerImpl.LOCATION_REGISTRATION_FAILED, "location")
                }
            }
        } catch (error: CancellationException) {
            withContext(NonCancellable) { onEngine { finish(FinishReason.START_FAILED) } }
            throw error
        }
    }

    // 느린 기기·Play 서비스 콜드 스타트에서 등록 Task가 늦을 수 있다. 첫 대기에서 시간이 넘어도 구독이 살아 있으면 한 번 더 기다린다.
    private suspend fun awaitLocationRegistered(): Boolean {
        repeat(LOCATION_REGISTRATION_WAITS) {
            withTimeoutOrNull(LOCATION_REGISTRATION_TIMEOUT_MS) { locationRegistered.await() }?.let { return it }
            if (locationSubscriptionEnded || job?.isActive != true) return false
        }
        return false
    }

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

        // GPS fix 대기가 아닌 OS 요청 등록 대기 상한의 초안 값(최대 5초 × 2번). 실기기에서 확인 후 조정한다.
        const val LOCATION_REGISTRATION_TIMEOUT_MS = 5_000L
        const val LOCATION_REGISTRATION_WAITS = 2
        val RETRY_DELAYS_MS = longArrayOf(2_000, 5_000, 15_000, 60_000)
    }
}
