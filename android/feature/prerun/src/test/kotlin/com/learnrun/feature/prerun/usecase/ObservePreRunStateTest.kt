package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.PreRunRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

class ObservePreRunStateTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, SeededIdGenerator(5017).newId())
    private val selection = flowOf<RunSelection?>(null)

    private fun observe(
        readiness: StageReadiness,
        profile: UserProfile? = bundle.profile,
    ) = ObservePreRunState(
        FakeTodayRunPlanReader(PreRunPlans.locked(readiness)),
        profiles = flowOf(profile),
        stages = flowOf(bundle.stageState),
    )

    @Test
    fun `온보딩이 필요하면 온보딩으로 보내고 목표나 선택은 노출하지 않는다`() =
        runTest {
            val state = observe(StageReadiness.NEEDS_ONBOARDING)(PreRunRoute.stage(), selection).first()
            assertEquals(PreRunScreenMode.REDIRECT_ONBOARDING, state.screenMode)
            assertNull(state.todayPlan)
            assertNull(state.selection)
        }

    @Test
    fun `첫 측정이 필요하면 체크인 없는 FIRST 계획을 만든다`() =
        runTest {
            val state = observe(StageReadiness.NEEDS_FIRST_ASSESSMENT)(PreRunRoute.stage(), selection).first()
            assertEquals(PreRunScreenMode.ASSESSMENT, state.screenMode)
            assertEquals(MeasurementType.FIRST, state.assessmentPlan?.type)
            assertNull(state.selection)
            assertNull(state.todayPlan)
            assertNull(state.intervalPlan)
        }

    @Test
    fun `사다리 선택이 필요하면 결과의 선택 단계로 보낸다`() =
        runTest {
            val state = observe(StageReadiness.NEEDS_LADDER_SELECTION)(PreRunRoute.stage(), selection).first()
            assertEquals(PreRunScreenMode.REDIRECT_LADDER_SELECTION, state.screenMode)
        }

    @Test
    fun `명시적인 FIRST 진입은 스테이지와 무관하게 첫 측정을 만든다`() =
        runTest {
            val state = observe(StageReadiness.NEEDS_ONBOARDING)(PreRunRoute.assessment(MeasurementType.FIRST), selection).first()
            assertEquals(MeasurementType.FIRST, state.assessmentPlan?.type)
            assertNull(state.error)
        }

    @Test
    fun `재측정은 저장된 스테이지로 계획을 만든다`() =
        runTest {
            val state = observe(StageReadiness.READY)(PreRunRoute.assessment(MeasurementType.REASSESSMENT), selection).first()
            assertEquals(MeasurementType.REASSESSMENT, state.assessmentPlan?.type)
        }

    @Test
    fun `재측정 스테이지 누락과 프로필 누락은 FIRST로 추측하지 않고 오류로 반환한다`() =
        runTest {
            val reader = FakeTodayRunPlanReader(PreRunPlans.locked(StageReadiness.NEEDS_FIRST_ASSESSMENT))
            val missingStage = ObservePreRunState(reader, profiles = flowOf(bundle.profile))
            assertTrue(
                missingStage(PreRunRoute.assessment(MeasurementType.REASSESSMENT), selection).first().error is DomainError.Validation,
            )
            assertTrue(
                observe(
                    StageReadiness.NEEDS_FIRST_ASSESSMENT,
                    null,
                )(PreRunRoute.stage(), selection).first().error is DomainError.Validation,
            )
        }

    @Test
    fun `측정 계획 생성 실패는 빈 계획과 오류로 표시한다`() =
        runTest {
            val state =
                observe(
                    StageReadiness.NEEDS_FIRST_ASSESSMENT,
                    UserProfile.initial(bundle.profile.userId),
                )(PreRunRoute.stage(), selection).first()
            assertNull(state.assessmentPlan)
            assertEquals(DomainError.Validation("REQUIRED", "axis"), state.error)
        }
}
