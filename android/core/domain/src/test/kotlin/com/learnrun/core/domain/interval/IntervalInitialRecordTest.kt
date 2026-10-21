package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.tracking.NoPolicyInput
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// T009: 시작 보충값(계획 intervals·intervalSummary 구성 정보)과 첫 정책 상태(research 10절, data-model 1·2·4절)
class IntervalInitialRecordTest {
    private val stage = PaceRange(420.0, 450.0)

    private fun plan(
        mode: RunMode = RunMode.PHONE,
        experience: Experience = Experience.CURRENT,
        heartRateBasis: HeartRateBasis? = null,
        source: IntervalSource = IntervalSource.USER_SELECTED,
    ): IntervalPlan =
        (
            IntervalPlanner.build(
                IntervalPlanInput(
                    selectedKind = RunKind.INTERVAL,
                    source = source,
                    experience = experience,
                    selectedStageNumber = 3,
                    stageTargetPace = stage,
                    mode = mode,
                    heartRateBasis = heartRateBasis,
                ),
            ) as DomainResult.Success
        ).value

    // A: 경험 CURRENT, 휴대폰만.
    private val planA = plan()

    // C: A + 휴대폰+워치, 최대 심박 190(추정 아님).
    private val planC = plan(mode = RunMode.PHONE_WATCH, heartRateBasis = HeartRateBasis(190, estimated = false))

    private val start =
        RunStartSnapshot(
            runId = Id(UUID.fromString("7c0e7a10-0d1f-4a2b-8c3d-000000000701")),
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            ladderId = null,
            currentStageNumber = 3,
            selectedStageNumber = 3,
            challengeStageNumber = null,
            challengeGoal = null,
            targetPace = stage,
            zoneId = ZoneId.of("Asia/Seoul"),
            localDate = LocalDate.of(2026, 10, 21),
            belongingWeek = LocalDate.of(2026, 10, 19),
            weightKg = 65.0,
            weightSource = WeightSource.DEFAULT,
            aiConsentId = null,
            trainingConsentId = null,
            autoPause = true,
        )

    private fun supplement(plan: IntervalPlan) = requireNotNull(IntervalPolicy.initialRecord(plan, start))

    @Test
    fun `계획 intervals 14개를 실제 값 없이 돌려주고 첫 구간은 워밍업이다`() {
        val intervals = supplement(planA).intervals

        assertEquals(14, intervals.size)
        assertEquals(SegmentKind.WARMUP, intervals.first().kind)
        assertEquals(SegmentKind.COOLDOWN, intervals.last().kind)
        assertEquals((0 until 14).toList(), intervals.map { it.index })
        assertEquals(planA.segments.map { it.plannedMs }, intervals.map { it.plannedMs })
        assertEquals(planA.segments.map { it.targetPace }, intervals.map { it.targetPace })
        intervals.forEach {
            assertFalse(it.adjusted)
            assertNull(it.originalTargetPace)
            assertNull(it.startedAt)
            assertNull(it.endedAt)
            assertNull(it.movingMs)
            assertNull(it.averagePaceSecPerKm)
            assertNull(it.inRangeTimeRatio)
            assertNull(it.inHeartRateRangeRatio)
            assertFalse(it.excluded)
            assertNull(it.excludedReason)
            assertTrue(it.validate() is DomainResult.Success)
        }
    }

    @Test
    fun `intervalSummary에는 구성 정보만 있고 결과 값은 비어 있다`() {
        val summary = requireNotNull(supplement(planA).intervalSummary)

        assertEquals(IntervalVariant.DEFAULT, summary.variant)
        assertEquals(IntervalSource.USER_SELECTED, summary.source)
        assertEquals(stage, summary.stageTargetPace)
        assertNull(summary.maxHeartRate)
        assertNull(summary.maxHeartRateEstimated)
        assertEquals(12, summary.plannedWorkSegments)
        assertEquals(0, summary.finishedWorkSegments)
        assertNull(summary.completed)
        assertNull(summary.fastAverageRatio)
        assertNull(summary.recoveryAverageRatio)
        assertNull(summary.judgeable)
        assertNull(summary.passed)
        assertEquals(0, summary.adjustmentCount)
        assertTrue(summary.adjustments.isEmpty())
        assertNull(summary.finishSuggestedAt)
        assertEquals(IntervalRuleConfig.RULE_VERSION, summary.ruleVersion)
        assertTrue(summary.validate() is DomainResult.Success)
    }

    @Test
    fun `휴대폰+워치면 구간 목표 심박과 심박 기준을 같이 남긴다`() {
        val supplement = supplement(planC)
        val summary = requireNotNull(supplement.intervalSummary)

        assertEquals(190, summary.maxHeartRate)
        assertEquals(false, summary.maxHeartRateEstimated)
        val fast = supplement.intervals.filter { it.kind == SegmentKind.FAST }
        val recovery = supplement.intervals.filter { it.kind == SegmentKind.RECOVERY }
        fast.forEach {
            assertEquals(152, it.targetHeartRateMin)
            assertEquals(171, it.targetHeartRateMax)
        }
        recovery.forEach {
            assertEquals(114, it.targetHeartRateMin)
            assertEquals(133, it.targetHeartRateMax)
        }
        supplement.intervals.filter { it.kind == SegmentKind.WARMUP || it.kind == SegmentKind.COOLDOWN }.forEach {
            assertNull(it.targetHeartRateMin)
            assertNull(it.targetHeartRateMax)
        }
    }

    @Test
    fun `걷기달리기 배치 회차는 variant·source를 그대로 남긴다`() {
        val walkRun = plan(experience = Experience.NEW, source = IntervalSource.PLACEMENT)
        val summary = requireNotNull(supplement(walkRun).intervalSummary)

        assertEquals(IntervalVariant.WALK_RUN, summary.variant)
        assertEquals(IntervalSource.PLACEMENT, summary.source)
    }

    @Test
    fun `initialState는 워밍업 ACTIVE·currentIndex 0에서 시작한다`() {
        val state = IntervalPolicy.initialState(planA, start) as IntervalRunState
        val progress = state.progress

        assertEquals(planA, state.plan)
        assertEquals(0, progress.currentIndex)
        assertEquals(0L, progress.segmentStartMovingMs)
        assertNull(progress.plannedMsOverride)
        assertFalse(progress.preAnnounced)
        assertEquals(0, progress.paceOffsetSecPerKm)
        assertEquals(0, progress.adjustmentCount)
        assertTrue(progress.handledSignalIds.isEmpty())
        assertFalse(progress.finishSuggested)
        assertEquals(listOf(SegmentStatus.ACTIVE) + List(13) { SegmentStatus.PLANNED }, progress.segmentStatus)
        assertFalse(progress.finished)
        assertTrue(progress.validate() is DomainResult.Success)
    }

    @Test
    fun `같은 plan은 같은 보충값과 상태를 낸다`() {
        assertEquals(supplement(planC), supplement(planC))
        assertEquals(IntervalPolicy.initialState(planC, start), IntervalPolicy.initialState(planC, start))
    }

    @Test
    fun `plan이 아닌 입력은 보충값이 없고 상태를 만들지 않는다`() {
        assertNull(IntervalPolicy.initialRecord(NoPolicyInput, start))
        assertThrows(IllegalArgumentException::class.java) { IntervalPolicy.initialState(NoPolicyInput, start) }
    }
}
