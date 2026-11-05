package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.PreRunRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 홈에서 고른 기록 도전 단계를 시작 화면이 넘겨받는 규칙(004 FR-019·FR-020, 005 FR-032). */
class ObservePreRunStateChallengeEntryTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
    private val plan = PreRunPlans.ready(SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner))

    // 고를 수 있는 높은 도전은 스테이지 8 하나다. 나머지는 실제 004 해석을 쓴다.
    private val highTargets = mutableSetOf(8)

    private fun resolve(
        plan: TodayRunPlan,
        selection: RunSelection,
    ): DomainResult<ResolvedRunTarget> {
        val target = selection.challengeTargetStage
        if (selection.kind != RunSlotKind.CHALLENGE || target == null) return ResolveRunSelection()(plan, selection)
        if (target !in highTargets) return validationFailure("SELECTION_STALE")
        val maintenance = requireNotNull(plan.maintenance)
        return DomainResult.Success(maintenance.copy(kind = RunSlotKind.CHALLENGE, challengeStageNumber = target))
    }

    private val observe = ObservePreRunState(FakeTodayRunPlanReader(plan), resolve = ::resolve)

    @Test
    fun `초안 없이 홈에서 고른 도전으로 들어오면 그 도전 단계를 고른 상태다`() =
        runTest {
            val state = observe(PreRunRoute.stage(challengeTarget = 8), flowOf(null)).first()

            assertEquals(RunSelection.challenge(8), state.selection)
            assertEquals(8, state.resolvedTarget?.challengeStageNumber)
        }

    @Test
    fun `초안에 저장한 높은 도전 단계를 그대로 되살린다`() =
        runTest {
            val state =
                observe(PreRunRoute.stage(challengeTarget = 8), flowOf(null), flowOf(draft(RunKind.CHALLENGE, 8))).first()

            assertEquals(RunSelection.challenge(8), state.selection)
        }

    @Test
    fun `넘겨받은 도전을 기록 유지로 바꾼 초안이면 기록 유지를 보인다`() =
        runTest {
            val state = observe(PreRunRoute.stage(challengeTarget = 8), flowOf(null), flowOf(draft(RunKind.MAINTENANCE, null))).first()

            assertEquals(RunSelection(RunSlotKind.MAINTENANCE), state.selection)
        }

    @Test
    fun `이미 열린 단계를 도전 대상으로 넘기면 기본 선택으로 돌리고 무효를 알린다`() =
        runTest {
            highTargets.clear()
            val invalid = mutableListOf<RunSelection>()

            val state = observe(PreRunRoute.stage(challengeTarget = 8), flowOf(null)) { invalid += it }.first()

            assertEquals(plan.defaultSelection, state.selection)
            assertEquals(listOf(RunSelection.challenge(8)), invalid)
        }

    private fun draft(
        kind: RunKind,
        challengeTarget: Int?,
    ) = PreRunDraft(
        userId = owner,
        draftId = Id(UUID(0, 7)),
        mode = PreRunMode.STAGE,
        assessmentType = null,
        selectionKind = kind,
        selectionLowerStage = null,
        pain = null,
        painAreas = emptySet(),
        fatigue = null,
        checkInCompletedAt = null,
        runMode = null,
        phonePosition = null,
        painNoticeShownAt = null,
        windNoticeShownAt = null,
        gpsJumpNoticeShownAt = null,
        createdAt = clock.now(),
        updatedAt = clock.now(),
        selectionChallengeTarget = challengeTarget,
    )
}
