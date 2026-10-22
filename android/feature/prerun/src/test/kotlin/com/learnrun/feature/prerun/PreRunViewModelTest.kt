package com.learnrun.feature.prerun

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class PreRunViewModelTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
    private val plan = PreRunPlans.ready(SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner))
    private val reader = FakeTodayRunPlanReader(plan)
    private val current = RunSelection(RunSlotKind.MAINTENANCE)
    private val lower = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4))

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `무효가 돼 기본값으로 돌아간 선택은 이후 계획에서 다시 유효해져도 되살아나지 않는다`() =
        runTest {
            val viewModel = PreRunViewModel(PreRunRoute.stage(), ObservePreRunState(reader))

            viewModel.state.test {
                assertEquals(current, awaitSelection())
                viewModel.onSelectionChange(lower)
                assertEquals(lower, awaitSelection())

                // 4단계 목표가 없는 계획: 기본 선택으로 되돌리고 보관 중인 선택도 비운다.
                reader.emit(plan.copy(version = 2, lowerStageTargets = emptyMap()))
                assertEquals(current, awaitSelection())

                // 처음 계획으로 돌아와도 사용자가 다시 고르기 전에는 기본 선택이다.
                reader.emit(plan.copy(version = 3))
                assertEquals(current, awaitSelection())
                expectNoEvents()

                viewModel.onSelectionChange(lower)
                assertEquals(lower, awaitSelection())
            }
        }

    // 첫 계획 전의 null 상태는 건너뛰고 다음 선택 값을 기다린다.
    private suspend fun ReceiveTurbine<PreRunState?>.awaitSelection(): RunSelection? {
        var item = awaitItem()
        while (item == null) item = awaitItem()
        return item.selection
    }
}
