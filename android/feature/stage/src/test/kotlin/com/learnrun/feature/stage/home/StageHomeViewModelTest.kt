package com.learnrun.feature.stage.home

import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StageHomeViewModelTest {
    private val plans = MutableSharedFlow<TodayRunPlan>()
    private val store = ViewModelStore()
    private val reader =
        object : TodayRunPlanReader {
            override fun observe(): Flow<TodayRunPlan> = plans
        }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(StandardTestDispatcher())

    @AfterEach
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `첫 조회 실패는 잠금 사유를 만들지 않고 지연 후 다시 관찰한다`() =
        runTest {
            var attempts = 0
            val ready = TodayRunPlan(version = 1, readiness = StageReadiness.READY)
            val failing =
                object : TodayRunPlanReader {
                    override fun observe(): Flow<TodayRunPlan> {
                        attempts++
                        if (attempts == 1) error("Room unavailable")
                        return flow {
                            emit(ready)
                            awaitCancellation()
                        }
                    }
                }
            val viewModel = viewModel(failing)
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                assertEquals(1, attempts)
                advanceTimeBy(999)
                runCurrent()
                assertEquals(1, attempts)
                advanceTimeBy(1)
                assertSame(ready, awaitItem())
                assertEquals(2, attempts)
            }
        }

    @Test
    fun `READY 뒤 실패하면 이전 계획을 비우고 재구독한 계정 값을 전달한다`() =
        runTest {
            var attempts = 0
            val ready = TodayRunPlan(version = 1, readiness = StageReadiness.READY)
            val nextAccount = TodayRunPlan(version = 2, readiness = StageReadiness.NEEDS_FIRST_ASSESSMENT)
            val failing =
                object : TodayRunPlanReader {
                    override fun observe() =
                        flow {
                            attempts++
                            if (attempts == 1) {
                                emit(ready)
                                // READY 방출과 실패를 분리해 실제 화면의 stale 상태 제거를 검사한다.
                                kotlinx.coroutines.delay(100)
                                error("outbox unavailable")
                            }
                            emit(nextAccount)
                            awaitCancellation()
                        }
                }
            val viewModel = viewModel(failing)
            viewModel.plan.test {
                assertNull(awaitItem())
                assertSame(ready, awaitItem())
                advanceTimeBy(100)
                assertNull(awaitItem())
                advanceTimeBy(999)
                runCurrent()
                expectNoEvents()
                assertEquals(1, attempts)
                advanceTimeBy(1)
                assertSame(nextAccount, awaitItem())
            }
        }

    @Test
    fun `재시도 대기 중 구독이 끝나면 관찰과 재시도를 멈춘다`() =
        runTest {
            var attempts = 0
            val failing =
                object : TodayRunPlanReader {
                    override fun observe(): Flow<TodayRunPlan> =
                        flow {
                            attempts++
                            error("storage unavailable")
                        }
                }
            val viewModel = viewModel(failing)
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                assertEquals(1, attempts)
            }
            advanceTimeBy(5_000)
            runCurrent()
            val stoppedAt = attempts
            advanceTimeBy(10_000)
            runCurrent()
            assertEquals(stoppedAt, attempts)
            assertNull(viewModel.plan.value)
        }

    @Test
    fun `관찰 취소는 실패로 재시도하지 않고 그대로 전파한다`() =
        runTest {
            var attempts = 0
            val cancelled =
                object : TodayRunPlanReader {
                    override fun observe(): Flow<TodayRunPlan> =
                        flow {
                            attempts++
                            throw CancellationException("account observation cancelled")
                        }
                }
            val viewModel = viewModel(cancelled)
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                advanceTimeBy(3_000)
                runCurrent()
                assertEquals(1, attempts)
                expectNoEvents()
            }
        }

    @Test
    fun `첫 관찰값 전에는 준비된 단계나 잠금 사유를 만들지 않는다`() =
        runTest {
            val viewModel = viewModel()
            assertNull(viewModel.plan.value)
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                expectNoEvents()
                assertNull(viewModel.plan.value)
            }
        }

    @Test
    fun `Room 관찰값과 이후 주간 진행 변경을 그대로 전달한다`() =
        runTest {
            val viewModel = viewModel()
            val initial =
                TodayRunPlan(
                    version = 17L,
                    readiness = StageReadiness.READY,
                    currentStageNumber = 5,
                    completedRuns = 0,
                    weeklyFrequency = 3,
                )
            val updated = initial.copy(version = 18L, currentStageNumber = 6, completedRuns = 2)
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                plans.emit(initial)
                assertSame(initial, awaitItem())
                plans.emit(updated)
                assertSame(updated, awaitItem())
            }
        }

    @Test
    fun `준비된 화면에서 로그아웃하거나 측정 선택이 필요해지면 해당 상태를 전달한다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                val ready = TodayRunPlan(version = 1, readiness = StageReadiness.READY)
                plans.emit(ready)
                assertSame(ready, awaitItem())
                StageReadiness.entries.filter { it != StageReadiness.READY }.forEachIndexed { index, readiness ->
                    val locked = TodayRunPlan(version = index + 2L, readiness = readiness)
                    plans.emit(locked)
                    assertSame(locked, awaitItem())
                }
            }
        }

    @Test
    fun `화면 구독이 끝나면 관찰을 멈추고 이전 계획을 비운 뒤 재구독한다`() =
        runTest {
            val viewModel = viewModel()
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                assertEquals(1, plans.subscriptionCount.value)
                val previous = TodayRunPlan(version = 1, readiness = StageReadiness.READY)
                plans.emit(previous)
                assertSame(previous, awaitItem())
            }
            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(0, plans.subscriptionCount.value)
            assertNull(viewModel.plan.value)
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                val next = TodayRunPlan(version = 2, readiness = StageReadiness.NEEDS_ONBOARDING)
                plans.emit(next)
                assertSame(next, awaitItem())
            }
        }

    private fun viewModel(source: TodayRunPlanReader = reader): StageHomeViewModel =
        StageHomeViewModel(source).also { store.put("stage", it) }
}
