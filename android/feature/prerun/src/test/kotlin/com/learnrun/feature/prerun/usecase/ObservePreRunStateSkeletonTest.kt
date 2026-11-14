package com.learnrun.feature.prerun.usecase

import app.cash.turbine.test
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.PreRunRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class ObservePreRunStateSkeletonTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
    private val plan = PreRunPlans.ready(SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner))
    private val reader = FakeTodayRunPlanReader(plan)
    private val observe = ObservePreRunState(reader)
    private val selection = MutableStateFlow<RunSelection?>(null)

    @Test
    fun `스테이지 진입은 004 계획과 기본 선택, 이번 주 회차를 채우고 시작은 막아 둔다`() =
        runTest {
            observe(PreRunRoute.stage(), selection).test {
                val state = awaitItem()
                assertEquals(PreRunScreenMode.STAGE, state.screenMode)
                assertEquals(plan, state.todayPlan)
                assertEquals(RunSelection(RunSlotKind.MAINTENANCE), state.selection)
                assertEquals(5, state.resolvedTarget?.selectedStageNumber)
                assertEquals(1, state.weekOrdinal)
                assertEquals(PreRunPrimaryAction.Start(enabled = false), state.primaryAction)
            }
        }

    @Test
    fun `고른 선택이 기본 선택보다 우선하고 계획이 바뀌면 다시 낸다`() =
        runTest {
            observe(PreRunRoute.stage(), selection).test {
                awaitItem()
                val lower = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4))
                selection.value = lower
                val chosen = awaitItem()
                assertEquals(lower, chosen.selection)
                assertEquals(4, chosen.resolvedTarget?.selectedStageNumber)
                reader.emit(PreRunPlans.locked(StageReadiness.NEEDS_FIRST_ASSESSMENT))
                assertNull(awaitItem().selection)
            }
        }

    @Test
    fun `고른 선택이 새 계획에서 해석되지 않으면 현재 단계 기본 선택으로 되돌리고 그 선택을 알린다`() =
        runTest {
            val invalid = mutableListOf<RunSelection>()
            val lower = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4))
            observe(PreRunRoute.stage(), selection) { invalid += it }.test {
                awaitItem()
                selection.value = lower
                awaitItem()
                assertEquals(emptyList<RunSelection>(), invalid)
                // 4단계 목표가 없는 계획으로 바뀌면 낮은 단계 선택을 버린다.
                reader.emit(plan.copy(version = 2, lowerStageTargets = emptyMap()))
                val state = awaitItem()
                assertEquals(RunSelection(RunSlotKind.MAINTENANCE), state.selection)
                assertEquals(5, state.resolvedTarget?.selectedStageNumber)
                assertEquals(listOf(lower), invalid)
            }
        }

    // S15P31E104-594: 도전이 오늘 기본 선택이어도 홈의 현재 스테이지 시트(기록 유지)에서 들어오면 초안 없이도 기록 유지를 고른다.
    @Test
    fun `도전이 기본 선택이어도 현재 스테이지 기록 유지로 들어오면 기록 유지를 고른다`() =
        runTest {
            val challengeDefault = plan.copy(defaultKind = RunSlotKind.CHALLENGE, defaultSelection = RunSelection(RunSlotKind.CHALLENGE))
            val observeChallengeDefault = ObservePreRunState(FakeTodayRunPlanReader(challengeDefault))

            observeChallengeDefault(PreRunRoute.stage(), selection).test {
                assertEquals(RunSelection(RunSlotKind.CHALLENGE), awaitItem().selection)
                cancelAndIgnoreRemainingEvents()
            }
            observeChallengeDefault(PreRunRoute.stage(currentMaintenance = true), selection).test {
                val state = awaitItem()
                assertEquals(RunSelection(RunSlotKind.MAINTENANCE), state.selection)
                assertEquals(5, state.resolvedTarget?.selectedStageNumber)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `측정 진입은 계획 없이 측정 모드로 열린다`() =
        runTest {
            observe(PreRunRoute.assessment(MeasurementType.FIRST), selection).test {
                val state = awaitItem()
                assertEquals(PreRunScreenMode.ASSESSMENT, state.screenMode)
                assertNull(state.todayPlan)
                awaitComplete()
            }
        }
}
