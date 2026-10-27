package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.InMemoryStageRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** 005 준비값을 003·004·006·007 계약으로 넘기는 경계를 검증한다. */
class PreRunStartRequestFactoryTest {
    private val ids = SeededIdGenerator(5005)
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, ids.newId())
    private val profile = bundle.profile.copy(defaultPhonePosition = PhonePosition.HAND)
    private val plan = PreRunPlans.ready(bundle)
    private val factory = PreRunStartRequestFactory()
    private val draft =
        PreRunDraft(
            profile.userId,
            ids.newId(),
            PreRunMode.STAGE,
            null,
            null,
            null,
            true,
            setOf(PainArea.CALF, PainArea.KNEE),
            3,
            clock.now(),
            null,
            null,
            null,
            null,
            null,
            clock.now(),
            clock.now(),
        )
    private val state =
        PreRunState(
            screenMode = PreRunScreenMode.STAGE,
            todayPlan = plan,
            selection = RunSelection(RunSlotKind.MAINTENANCE),
            gps = GpsStatus.READY,
        )

    @Test
    fun `선택한 휴대폰 위치 세 값과 초안 우선 순위를 요청에 그대로 반영한다`() {
        for (position in PhonePosition.entries) {
            val request = factory.create(draft.copy(phonePosition = position), state, profile).getOrNull()!!
            assertEquals(position, request.start.phonePosition)
        }
        val selected =
            com.learnrun.core.domain.prerun.model
                .RunModeSummary(RunMode.PHONE, null, true, true)
        assertTrue(factory.create(draft, state.copy(runModeSummary = selected), profile) is DomainResult.Failure)
    }

    @Test
    fun `스테이지 요청은 체크인 부위 순서와 선택과 계획 버전을 보존한다`() {
        val request = factory.create(draft, state, profile).getOrNull()!!
        assertEquals(RunPolicyKey.STAGE, RunPolicyKey.of(request.start.kind))
        assertEquals(listOf("KNEE", "CALF"), request.start.checkIn?.painAreas)
        assertEquals(clock.now(), request.start.checkIn?.recordedAt)
        assertEquals(state.selection, request.start.selection)
        assertEquals(plan.version, request.start.preparedPlanVersion)
        assertEquals(PhonePosition.HAND, request.start.phonePosition)
        assertNull(request.start.runId)
        assertNull(request.start.startSnapshot)
        assertSame(NoPolicyInput, request.policyInput)
    }

    @Test
    fun `낮은 단계 선택은 현재 단계를 고치지 않고 선택 의도로 전달한다`() =
        runTest {
            val ladder = bundle.stageLadders.single()
            val stage =
                requireNotNull(bundle.stageState).copy(
                    currentStageNumber = 6,
                    challengeGoal = requireNotNull(LadderCalculator().stepAt(ladder, 7)).maintenanceGoal,
                )
            val plan6 = PreRunPlans.ready(bundle.copy(stageState = stage))
            val selection = RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(5))
            val request = factory.create(draft, state.copy(todayPlan = plan6, selection = selection), profile).getOrNull()!!
            assertEquals(selection, request.start.selection)
            val target = ResolveRunSelection()(plan6, requireNotNull(request.start.selection)).getOrNull()!!
            assertEquals(6, target.currentStageNumber)
            assertEquals(5, target.selectedStageNumber)
            val stored = InMemoryStageRepository(profile.userId, clock, InMemoryRunRepository(profile.userId, clock, ids))
            // 기존 InMemory는 snapshot을 조립하지 않는다. 이 경계 fake만 실제 004 선택 해석으로 보완한다.
            val consumer =
                object : StageRepository by stored {
                    override suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot> =
                        ResolveRunSelection()(plan6, requireNotNull(request.selection)).map { resolved ->
                            requireNotNull(TrackingStarts.maintenance25Min().startSnapshot).copy(
                                runId = request.runId ?: ids.newId(),
                                ladderId = resolved.ladderId,
                                currentStageNumber = resolved.currentStageNumber,
                                selectedStageNumber = resolved.selectedStageNumber,
                                targetPace = resolved.paceRange,
                            )
                        }
                }
            val snapshot = requireNotNull(consumer.prepareStart(request.start).getOrNull())
            assertEquals(6, snapshot.currentStageNumber)
            assertEquals(5, snapshot.selectedStageNumber)
            assertNotNull(snapshot.validate().getOrNull())
        }

    @Test
    fun `GPS 미준비와 PHONE 위치 미선택과 미완료 체크인은 요청을 만들지 않는다`() {
        assertNotNull(factory.create(draft, state.copy(gps = GpsStatus.SEARCHING), profile).errorOrNull())
        assertNotNull(factory.create(draft, state, profile.copy(defaultPhonePosition = null)).errorOrNull())
        assertNotNull(factory.create(draft.copy(fatigue = null), state, profile).errorOrNull())
    }

    @Test
    fun `휴대폰 워치는 휴대폰 위치를 제거하고 WATCH는 휴대폰 시작 경로에서 거절한다`() {
        val request = factory.create(draft.copy(runMode = RunMode.PHONE_WATCH), state, profile).getOrNull()!!
        assertNull(request.start.phonePosition)
        assertTrue(factory.create(draft.copy(runMode = RunMode.WATCH), state, profile) is DomainResult.Failure)
    }

    @Test
    fun `측정은 매퍼 목표만 쓰고 체크인 선택과 인터벌 입력을 전달하지 않는다`() {
        val assessment = AssessmentPlanFactory.create(profile, null).getOrNull()!!
        val measurementDraft = draft.copy(mode = PreRunMode.ASSESSMENT, assessmentType = assessment.type, pain = null, fatigue = null)
        val request =
            factory
                .create(
                    measurementDraft,
                    state.copy(
                        screenMode = PreRunScreenMode.ASSESSMENT,
                        assessmentPlan = assessment,
                        intervalPlan = IntervalSamples.plan(IntervalSamples.USER_A),
                    ),
                    profile,
                ).getOrNull()!!
        assertEquals(RunKind.ASSESSMENT, request.start.kind)
        assertEquals(RunPolicyKey.ASSESSMENT, RunPolicyKey.of(request.start.kind))
        assertEquals(assessment.configuration, request.start.goalSnapshot?.assessmentConfiguration)
        assertNull(request.start.selection)
        assertNull(request.start.checkIn)
        assertEquals(0L, request.start.preparedPlanVersion)
        assertSame(NoPolicyInput, request.policyInput)
    }

    @Test
    fun `첫 측정과 재측정은 실제 계획과 매퍼로 휴대폰 방식만 시작한다`() {
        for (stage in listOf(null, bundle.stageState)) {
            val assessment = AssessmentPlanFactory.create(profile, stage).getOrNull()!!
            val measurement = draft.copy(mode = PreRunMode.ASSESSMENT, assessmentType = assessment.type, pain = null, fatigue = null)
            val ready = state.copy(screenMode = PreRunScreenMode.ASSESSMENT, assessmentPlan = assessment)
            for (mode in listOf(RunMode.PHONE, RunMode.PHONE_WATCH)) {
                val request = factory.create(measurement.copy(runMode = mode), ready, profile).getOrNull()!!
                assertEquals(RunKind.ASSESSMENT, request.start.kind)
                assertEquals(assessment.goal, request.start.goalSnapshot?.goal)
                assertEquals(assessment.safetyLimitMs, request.start.goalSnapshot?.safetyLimitMs)
                assertNull(request.start.checkIn)
            }
            val watch = measurement.copy(runMode = RunMode.WATCH)
            assertTrue(factory.create(watch, ready, profile) is DomainResult.Failure)
            assertTrue(factory.createForWatch(watch, ready, profile) is DomainResult.Failure)
            assertTrue(
                factory.create(
                    measurement.copy(runMode = RunMode.PHONE),
                    ready.copy(gps = GpsStatus.SEARCHING),
                    profile,
                ) is DomainResult.Failure,
            )
        }
    }

    @Test
    fun `인터벌은 화면에 보인 구성을 그대로 전달하고 구성이 없으면 거절한다`() {
        val interval = IntervalSamples.plan(IntervalSamples.USER_A)
        val intervalState = state.copy(selection = RunSelection(RunSlotKind.INTERVAL), intervalPlan = interval)
        val request = factory.create(draft, intervalState, profile).getOrNull()!!
        assertEquals(RunKind.INTERVAL, request.start.kind)
        assertSame(interval, request.policyInput)
        assertTrue(factory.create(draft, intervalState.copy(intervalPlan = null), profile) is DomainResult.Failure)
    }

    @Test
    fun `준비 모드와 계정 또는 측정 종류가 다른 값은 합치지 않는다`() {
        assertTrue(factory.create(draft, state.copy(screenMode = PreRunScreenMode.REDIRECT_ONBOARDING), profile) is DomainResult.Failure)
        assertTrue(factory.create(draft.copy(userId = ids.newId()), state, profile) is DomainResult.Failure)
        assertTrue(factory.create(draft.copy(mode = PreRunMode.ASSESSMENT), state, profile) is DomainResult.Failure)
    }
}
