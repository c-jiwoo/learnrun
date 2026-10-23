package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.interval.HeartRateBasis
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.PreRunRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** 004 인터벌 선택 UI와 무관하게, 해석된 선택을 받은 005 → 실제 007 구성을 검증한다. */
class PreRunIntervalPlanTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, SeededIdGenerator(5025).newId())
    private val plan = PreRunPlans.ready(bundle)

    private fun observe(
        mode: RunMode = RunMode.PHONE,
        heartRate: HeartRateBasis? = null,
        placed: Boolean = false,
    ) = ObservePreRunState(
        FakeTodayRunPlanReader(if (placed) plan.copy(defaultSelection = RunSelection(RunSlotKind.INTERVAL)) else plan),
        // 004 Phase 7의 선택 해석만 fake로 대체한다. 구간 구성은 실제 IntervalPlanner가 만든다.
        resolve = { today, selection ->
            if (selection.kind == RunSlotKind.INTERVAL) {
                ResolveRunSelection()(
                    today,
                    selection.copy(kind = RunSlotKind.MAINTENANCE),
                ).map { it.copy(kind = RunSlotKind.INTERVAL) }
            } else {
                ResolveRunSelection()(today, selection)
            }
        },
        profiles = flowOf(bundle.profile.copy(defaultRunMode = mode)),
        heartRateBasis = flowOf(heartRate),
        watchStatuses = flowOf(com.learnrun.core.domain.watch.WatchStatus.CONNECTED),
    )

    @Test
    fun `인터벌 선택은 007 구성을 만들고 도전으로 전환하면 버린다`() =
        runTest {
            val selection = MutableStateFlow<RunSelection?>(RunSelection(RunSlotKind.INTERVAL))
            val states = observe()(PreRunRoute.stage(), selection)
            val interval = requireNotNull(states.first().intervalPlan)
            assertEquals(IntervalSource.USER_SELECTED, interval.source)
            assertEquals(plan.maintenance?.paceRange, interval.stageTargetPace)
            assertNotNull(interval.validate().getOrNull())
            selection.value = RunSelection(RunSlotKind.CHALLENGE)
            assertNull(states.first().intervalPlan)
        }

    @Test
    fun `낮은 단계 인터벌은 해석된 선택 단계의 페이스를 그대로 쓴다`() =
        runTest {
            val state = observe()(PreRunRoute.stage(), flowOf(RunSelection(RunSlotKind.INTERVAL, StageSelection.Lower(4)))).first()
            assertEquals(4, state.resolvedTarget?.selectedStageNumber)
            assertEquals(5, state.resolvedTarget?.currentStageNumber)
            assertEquals(plan.lowerStageTargets[4]?.paceRange, state.intervalPlan?.stageTargetPace)
        }

    @Test
    fun `기본 인터벌은 배치 출처를 보존한다`() =
        runTest {
            val state = observe(placed = true)(PreRunRoute.stage(), flowOf(null)).first()
            assertEquals(IntervalSource.PLACEMENT, state.intervalPlan?.source)
        }

    @Test
    fun `휴대폰 워치는 제공된 심박 기준을 쓰고 누락되면 오류로 막는다`() =
        runTest {
            val selection = flowOf(RunSelection(RunSlotKind.INTERVAL))
            val basis = HeartRateBasis(190, estimated = true)
            val ready = observe(RunMode.PHONE_WATCH, basis)(PreRunRoute.stage(), selection).first()
            assertEquals(basis, ready.intervalPlan?.heartRateBasis)
            val missing = observe(RunMode.PHONE_WATCH)(PreRunRoute.stage(), selection).first()
            assertNull(missing.intervalPlan)
            assertNotNull(missing.error)
        }

    @Test
    fun `워치 단독 인터벌은 구성을 만들지 않는다`() =
        runTest {
            val state = observe(RunMode.WATCH)(PreRunRoute.stage(), flowOf(RunSelection(RunSlotKind.INTERVAL))).first()
            assertNull(state.intervalPlan)
            assertEquals(true, state.runModeSummary?.expanded)
            assertEquals(false, state.runModeOptions.single { it.mode == RunMode.WATCH }.enabled)
        }
}
