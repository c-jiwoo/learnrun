package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.report.DiscardOutcome
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.core.fixtures.watch.FakeWatchStatusProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 입력 수집 예외와 FGS 시작 실패를 runner가 기록을 멈추지 않고 사유를 남겨 닫는지 본다(FR-004·FR-008).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineRunnerTest {
    @Test
    fun `run 수명주기의 연결 Flow가 센서 없이도 snapshot에 끊김과 재연결을 전달한다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(mode = RunMode.PHONE_WATCH), backgroundScope)
            val watch = FakeWatchStatusProvider(WatchStatus.CONNECTED)
            val runner =
                RunEngineRunner(
                    h.engine,
                    object : LocationUpdates {
                        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                            flow {
                                onRegistered()
                                awaitCancellation()
                            }

                        override fun availability(): Flow<LocationAvailability> = emptyFlow()
                    },
                    emptyFlow(),
                    h.clock,
                    StandardTestDispatcher(testScheduler),
                    watchStatus = watch.observe(),
                )
            runner.launch(backgroundScope)
            runCurrent()
            runner.beginAfterLocationRegistered()
            h.idle(40)
            assertEquals(
                WatchStatus.CONNECTED,
                h.holder.snapshot.value!!
                    .watchStatus,
            )
            assertFalse(
                h.holder.snapshot.value!!
                    .watchDisconnected,
            )

            watch.emit(WatchStatus.DISCONNECTED)
            runCurrent()
            h.idle(32)
            assertEquals(
                WatchStatus.DISCONNECTED,
                h.holder.snapshot.value!!
                    .watchStatus,
            )
            assertTrue(
                h.holder.snapshot.value!!
                    .watchDisconnected,
            )

            watch.emit(WatchStatus.CONNECTED)
            runCurrent()
            h.idle(1)
            assertEquals(
                WatchStatus.CONNECTED,
                h.holder.snapshot.value!!
                    .watchStatus,
            )
            assertTrue(
                h.holder.snapshot.value!!
                    .watchDisconnected,
            )
            runner.cancel()
        }

    // S15P31E104-582: 위치가 꺼져 끝난 짧은 기록을 지우는 사이 runner 루프가 닫혀도 지우기와 세션 정리를 끝까지 한다.
    // 전에는 finished가 먼저 서서 루프가 자식(위치 상태 수집)을 취소했고, 지우기가 끊겨 '저장하고 있어요'에 머물렀다.
    @Test
    fun `위치가 꺼져 끝난 짧은 기록은 지우는 동안 runner가 닫혀도 지우고 세션을 정리한다`() =
        runTest {
            val availability = MutableSharedFlow<LocationAvailability>()
            val discarded = mutableListOf<RunId>()
            val h =
                EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, discardShortRun = { runId ->
                    // Room 트랜잭션이 엔진의 1초 tick보다 오래 걸리는 경우다.
                    delay(3_000)
                    discarded += runId
                    DomainResult.Success(DiscardOutcome.DISCARDED)
                })
            val locations =
                object : LocationUpdates {
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow {
                            onRegistered()
                            awaitCancellation()
                        }

                    override fun availability(): Flow<LocationAvailability> = availability
                }
            val runner = RunEngineRunner(h.engine, locations, emptyFlow(), h.clock, StandardTestDispatcher(testScheduler))
            runner.launch(backgroundScope)
            runCurrent()
            runner.beginAfterLocationRegistered()
            h.idle(30)

            availability.emit(LocationAvailability.OFF)
            advanceTimeBy(10_000)
            runCurrent()

            assertTrue(h.engine.finished)
            assertEquals(listOf(TrackingStarts.RUN_ID), discarded)
            assertEquals(TrackingStarts.RUN_ID, h.holder.discardedRun.value)
            assertEquals(null, h.holder.snapshot.value)
        }

    @Test
    fun `등록 완료 전에는 시작하지 않고 첫 fix 없이도 등록 후 시작한다`() =
        runTest {
            val registered = CompletableDeferred<Unit>()
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val locations =
                object : LocationUpdates {
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow {
                            registered.await()
                            onRegistered()
                            awaitCancellation()
                        }

                    override fun availability(): Flow<LocationAvailability> = emptyFlow()
                }
            val runner = RunEngineRunner(h.engine, locations, emptyFlow(), h.clock, StandardTestDispatcher(testScheduler))
            runner.launch(backgroundScope)
            val result = async { runner.beginAfterLocationRegistered() }
            runCurrent()
            assertFalse(result.isCompleted)
            assertEquals(com.learnrun.core.domain.tracking.RunSessionState.PREPARING, h.engine.currentState)
            assertFalse(h.events.any { it is com.learnrun.core.domain.tracking.RunEvent.Started })

            registered.complete(Unit)
            runCurrent()

            assertEquals(DomainResult.Success(Unit), result.await())
            assertEquals(com.learnrun.core.domain.tracking.RunSessionState.RUNNING, h.engine.currentState)
            assertFalse(h.engine.finished)
        }

    @Test
    fun `등록 실패와 시간 초과는 START_FAILED로 닫고 성공하지 않는다`() =
        runTest {
            for (fails in listOf(true, false)) {
                val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
                val locations =
                    object : LocationUpdates {
                        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                            flow {
                                if (fails) throw SecurityException("registration denied")
                                awaitCancellation()
                            }

                        override fun availability(): Flow<LocationAvailability> = emptyFlow()
                    }
                val runner = RunEngineRunner(h.engine, locations, emptyFlow(), h.clock, StandardTestDispatcher(testScheduler))
                runner.launch(backgroundScope)
                val result = async { runner.beginAfterLocationRegistered() }
                runCurrent()
                if (!fails) {
                    // 첫 5초가 지나도 구독이 살아 있으면 한 번 더 기다린다.
                    advanceTimeBy(5_001)
                    runCurrent()
                    assertFalse(result.isCompleted)
                    advanceTimeBy(5_000)
                    runCurrent()
                }
                val error = (result.await() as DomainResult.Failure).error as DomainError.Validation
                assertEquals(RunSessionControllerImpl.LOCATION_REGISTRATION_FAILED, error.code)
                assertTrue(h.engine.finished)
                assertEquals(
                    TrackingEndReason.START_FAILED,
                    h.store.finished
                        .single()
                        .trackingEndReason,
                )
                assertFalse(h.events.any { it is com.learnrun.core.domain.tracking.RunEvent.Started })
            }
        }

    @Test
    fun `등록이 첫 대기 시간을 넘겨도 두 번째 대기 안에 끝나면 시작한다`() =
        runTest {
            val registered = CompletableDeferred<Unit>()
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val locations =
                object : LocationUpdates {
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow {
                            registered.await()
                            onRegistered()
                            awaitCancellation()
                        }

                    override fun availability(): Flow<LocationAvailability> = emptyFlow()
                }
            val runner = RunEngineRunner(h.engine, locations, emptyFlow(), h.clock, StandardTestDispatcher(testScheduler))
            runner.launch(backgroundScope)
            val result = async { runner.beginAfterLocationRegistered() }
            advanceTimeBy(7_000)
            runCurrent()
            assertFalse(result.isCompleted)

            registered.complete(Unit)
            runCurrent()

            assertEquals(DomainResult.Success(Unit), result.await())
            assertEquals(com.learnrun.core.domain.tracking.RunSessionState.RUNNING, h.engine.currentState)
        }

    @Test
    fun `등록 대기 중 취소하면 취소를 전파하고 시작 기록을 닫는다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val locations =
                object : LocationUpdates {
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = flow { awaitCancellation() }

                    override fun availability(): Flow<LocationAvailability> = emptyFlow()
                }
            val runner = RunEngineRunner(h.engine, locations, emptyFlow(), h.clock, StandardTestDispatcher(testScheduler))
            val job = runner.launch(backgroundScope)
            val result = async { runner.beginAfterLocationRegistered() }
            runCurrent()

            result.cancel()
            runCurrent()
            advanceTimeBy(1_000)
            runCurrent()

            assertTrue(result.isCancelled)
            assertTrue(h.engine.finished)
            assertTrue(job.isCompleted)
            assertEquals(
                TrackingEndReason.START_FAILED,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }

    @Test
    fun `등록 직후 구독이 종료되면 시작 성공으로 알리지 않는다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val locations =
                object : LocationUpdates {
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = flow { onRegistered() }

                    override fun availability(): Flow<LocationAvailability> = emptyFlow()
                }
            val runner = RunEngineRunner(h.engine, locations, emptyFlow(), h.clock, StandardTestDispatcher(testScheduler))
            runner.launch(backgroundScope)

            assertTrue(runner.beginAfterLocationRegistered() is DomainResult.Failure)
            assertTrue(h.engine.finished)
            assertEquals(
                TrackingEndReason.START_FAILED,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }

    private class ThrowingLocations(
        private val error: Throwable,
    ) : LocationUpdates {
        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = flow { throw error }

        override fun availability(): Flow<LocationAvailability> = emptyFlow()
    }

    private object NoLocations : LocationUpdates {
        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = emptyFlow()

        override fun availability(): Flow<LocationAvailability> = emptyFlow()
    }

    @Test
    fun `위치 구독이 SecurityException을 던지면 권한 회수로 기록을 닫는다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val runner =
                RunEngineRunner(
                    engine = h.engine,
                    locations = ThrowingLocations(SecurityException("no location permission")),
                    fatigueSignals = emptyFlow(),
                    monotonic = h.clock,
                    dispatcher = StandardTestDispatcher(testScheduler),
                )
            runner.onEngine { begin() }

            val job = runner.launch(backgroundScope)
            runCurrent()
            advanceTimeBy(3_000)
            runCurrent()

            assertTrue(h.engine.finished)
            assertEquals(
                TrackingEndReason.PERMISSION_REVOKED,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
            assertTrue(job.isCompleted)
            assertFalse(job.isCancelled)
        }

    @Test
    fun `위치 외 입력이 예외를 던져도 기록은 이어 간다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val runner =
                RunEngineRunner(
                    engine = h.engine,
                    locations = NoLocations,
                    fatigueSignals = flow { throw IllegalStateException("watch link broke") },
                    monotonic = h.clock,
                    dispatcher = StandardTestDispatcher(testScheduler),
                )
            runner.onEngine { begin() }

            val job = runner.launch(backgroundScope)
            runCurrent()
            repeat(3) {
                h.clock.advanceMs(1_000)
                advanceTimeBy(1_000)
                runCurrent()
            }

            assertTrue(job.isActive)
            assertFalse(h.engine.finished)
            assertEquals(
                3_000L,
                h.holder.snapshot.value!!
                    .elapsedMs,
            )
            job.cancel()
        }

    @Test
    fun `FGS를 띄우지 못하면 START_FAILED로 닫고 실패를 돌려준다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val runner =
                RunEngineRunner(
                    engine = h.engine,
                    locations = NoLocations,
                    fatigueSignals = emptyFlow(),
                    monotonic = h.clock,
                    dispatcher = StandardTestDispatcher(testScheduler),
                )
            runner.onEngine { begin() }

            val result = runner.closeIfForegroundFailed(started = false)

            val error = (result as DomainResult.Failure).error as DomainError.Validation
            assertEquals(RunSessionControllerImpl.FOREGROUND_START_FAILED, error.code)
            assertTrue(h.engine.finished)
            assertEquals(
                TrackingEndReason.START_FAILED,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }

    @Test
    fun `FGS가 뜨면 성공을 돌려주고 기록을 그대로 둔다`() =
        runTest {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val runner =
                RunEngineRunner(
                    engine = h.engine,
                    locations = NoLocations,
                    fatigueSignals = emptyFlow(),
                    monotonic = h.clock,
                    dispatcher = StandardTestDispatcher(testScheduler),
                )
            runner.onEngine { begin() }

            assertEquals(DomainResult.Success(Unit), runner.closeIfForegroundFailed(started = true))
            assertFalse(h.engine.finished)
        }
}
