package com.learnrun.feature.stage.home

import androidx.lifecycle.ViewModelStore
import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.LowerStageSuggestionMarker
import com.learnrun.core.domain.stage.TodayRunPlanReadException
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.usecase.MarkLowerStageSuggested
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
import java.time.LocalDate
import java.util.UUID
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger

@OptIn(ExperimentalCoroutinesApi::class)
class StageHomeViewModelTest {
    private val plans = MutableSharedFlow<TodayRunPlan>()
    private val store = ViewModelStore()
    private val reader =
        object : TodayRunPlanReader {
            override fun observe(): Flow<TodayRunPlan> = plans
        }

    @Test
    fun `충돌은 자동 재시도하지 않고 수동 요청 후 정상 계획으로 복구한다`() =
        runTest {
            var attempts = 0
            val ready = TodayRunPlan(1, StageReadiness.READY)
            val source =
                object : TodayRunPlanReader {
                    override fun observe() =
                        flow {
                            attempts++
                            if (attempts == 1) throw TodayRunPlanReadException(DomainError.Validation("STAGE_LADDER_CONFLICT"))
                            emit(ready)
                            awaitCancellation()
                        }
                }
            val model = viewModel(source)
            model.loadState.test {
                assertEquals(StageHomeLoadState.Loading, awaitItem())
                assertEquals(StageHomeLoadState.Error(true), awaitItem())
                advanceTimeBy(30_000)
                runCurrent()
                assertEquals(1, attempts)
                model.retry()
                runCurrent()
                assertEquals(StageHomeLoadState.Ready(ready), model.loadState.value)
                assertEquals(2, attempts)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `일시 오류도 세 번 실패하면 오류 상태에서 수동 요청을 기다린다`() =
        runTest {
            var attempts = 0
            val source =
                object : TodayRunPlanReader {
                    override fun observe(): Flow<TodayRunPlan> =
                        flow {
                            attempts++
                            error("storage unavailable")
                        }
                }
            val model = viewModel(source)
            model.loadState.test {
                assertEquals(StageHomeLoadState.Loading, awaitItem())
                assertEquals(StageHomeLoadState.Error(false), awaitItem())
                advanceTimeBy(30_000)
                runCurrent()
                assertEquals(3, attempts)
                assertEquals(StageHomeLoadState.Error(false), model.loadState.value)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `정상 조회로 복구하면 이전 실패 횟수를 비우고 이후 오류도 자동 재시도한다`() =
        runTest {
            var attempts = 0
            val source =
                object : TodayRunPlanReader {
                    override fun observe() =
                        flow {
                            attempts++
                            emit(TodayRunPlan(attempts.toLong(), StageReadiness.READY))
                            if (attempts <= 3) {
                                kotlinx.coroutines.delay(100)
                                error("temporary storage failure")
                            }
                            awaitCancellation()
                        }
                }
            val model = viewModel(source)
            model.loadState.test {
                assertEquals(StageHomeLoadState.Loading, awaitItem())
                runCurrent()
                repeat(3) { index ->
                    assertEquals(index + 1, attempts)
                    assertEquals(
                        StageHomeLoadState.Ready(TodayRunPlan((index + 1).toLong(), StageReadiness.READY)),
                        model.loadState.value,
                    )
                    advanceTimeBy(100)
                    runCurrent()
                    assertEquals(StageHomeLoadState.Error(false), model.loadState.value)
                    advanceTimeBy(999)
                    runCurrent()
                    assertEquals(index + 1, attempts)
                    advanceTimeBy(1)
                    runCurrent()
                }
                assertEquals(4, attempts)
                assertEquals(
                    StageHomeLoadState.Ready(TodayRunPlan(4, StageReadiness.READY)),
                    model.loadState.value,
                )
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `같은 오류는 로그를 반복하지 않고 원인이 바뀌면 다시 기록한다`() =
        runTest {
            val captured = mutableListOf<String?>()
            val logger = Logger.getLogger("StageHome")
            val handler =
                object : Handler() {
                    override fun publish(record: LogRecord) {
                        captured += record.thrown?.message
                    }

                    override fun flush() = Unit

                    override fun close() = Unit
                }
            logger.addHandler(handler)
            try {
                var attempts = 0
                val source =
                    object : TodayRunPlanReader {
                        override fun observe(): Flow<TodayRunPlan> =
                            flow {
                                attempts++
                                error(if (attempts < 3) "first cause" else "second cause")
                            }
                    }
                viewModel(source).loadState.test {
                    awaitItem()
                    advanceTimeBy(10_000)
                    runCurrent()
                    assertEquals(listOf("first cause", "second cause"), captured)
                    cancelAndIgnoreRemainingEvents()
                }
            } finally {
                logger.removeHandler(handler)
            }
        }

    @Test
    fun `계획 관찰만으로 제안을 기록하지 않고 화면에 표시한 원래 식별자를 전달한다`() =
        runTest {
            val calls = mutableListOf<Triple<Id, Int, LocalDate>>()
            val marker =
                marker { ladder, stage, week ->
                    calls += Triple(ladder, stage, week)
                    DomainResult.Success(Unit)
                }
            val viewModel = StageHomeViewModel(reader, MarkLowerStageSuggested(marker)).also { store.put("stage", it) }
            val displayed = suggestionPlan()
            viewModel.plan.test {
                assertNull(awaitItem())
                runCurrent()
                plans.emit(displayed)
                assertSame(displayed, awaitItem())
                assertEquals(emptyList<Triple<Id, Int, LocalDate>>(), calls)
                val updated = displayed.copy(version = 2, currentStageNumber = 6, weekStart = displayed.weekStart!!.plusWeeks(1))
                plans.emit(updated)
                assertSame(updated, awaitItem())
                assertEquals(DomainResult.Success(Unit), viewModel.onLowerStageSuggestionShown(displayed))
                assertEquals(listOf(Triple(displayed.ladderId!!, 5, displayed.weekStart!!)), calls)
            }
        }

    @Test
    fun `제안 저장 실패를 성공으로 바꾸거나 자동 재시도하지 않는다`() =
        runTest {
            var attempts = 0
            val failure = DomainResult.Failure(DomainError.Offline)
            val marker =
                marker { _, _, _ ->
                    attempts++
                    if (attempts == 1) failure else error("Room unavailable")
                }
            val viewModel = StageHomeViewModel(reader, MarkLowerStageSuggested(marker)).also { store.put("stage", it) }
            assertSame(failure, viewModel.onLowerStageSuggestionShown(suggestionPlan()))
            advanceTimeBy(10_000)
            assertEquals(1, attempts)
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), viewModel.onLowerStageSuggestionShown(suggestionPlan()))
            assertEquals(2, attempts)
        }

    @Test
    fun `화면 이탈로 제안 저장이 취소되면 취소를 그대로 전달한다`() =
        runTest {
            val cancelled = CancellationException("home left")
            val marker = marker { _, _, _ -> throw cancelled }
            val viewModel = StageHomeViewModel(reader, MarkLowerStageSuggested(marker)).also { store.put("stage", it) }
            try {
                viewModel.onLowerStageSuggestionShown(suggestionPlan())
                org.junit.jupiter.api.Assertions
                    .fail<Unit>("Cancellation must propagate")
            } catch (actual: CancellationException) {
                assertSame(cancelled, actual)
            }
        }

    private fun suggestionPlan() =
        TodayRunPlan(
            version = 1,
            readiness = StageReadiness.READY,
            ladderId = Id(UUID(0, 4)),
            currentStageNumber = 5,
            weekStart = LocalDate.of(2026, 10, 19),
            lowerStageSuggestion = true,
        )

    private fun marker(mark: suspend (Id, Int, LocalDate) -> DomainResult<Unit>) =
        object : LowerStageSuggestionMarker {
            override suspend fun markShown(
                ladderId: Id,
                currentStageNumber: Int,
                weekStart: LocalDate,
            ) = mark(ladderId, currentStageNumber, weekStart)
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
