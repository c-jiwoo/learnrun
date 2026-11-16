package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.WeightSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

// T148: 체감 강도는 한 번 고르면 바꿀 수 없다(009 FR-014, 2026-11-16). 같은 값은 저장할 것이 없고, 다른 값은 거절한다.
class PerceivedExertionRuleTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val startedAt = Instant.parse("2026-11-16T22:00:00Z")
    private val runId = Id.parse("0b5f8e1a-2c3d-4e4f-9a0b-1c2d3e4f5a6b").getOrNull()!!

    @Test
    fun `고르지 않은 기록은 고른 값만 바꾼 report를 돌려준다`() {
        val record = run(perceivedExertion = null)

        assertEquals(DomainResult.Success(record.report!!.copy(perceivedExertion = 4)), PerceivedExertionRule.apply(record, 4))
    }

    @Test
    fun `이미 고른 값과 같으면 저장할 것이 없다`() {
        assertEquals(DomainResult.Success(null), PerceivedExertionRule.apply(run(perceivedExertion = 3), 3))
    }

    @Test
    fun `이미 고른 값을 다른 값으로 바꾸려 하면 거절한다`() {
        assertEquals(
            DomainResult.Failure(DomainError.Conflict(PerceivedExertionRule.ALREADY_CHOSEN)),
            PerceivedExertionRule.apply(run(perceivedExertion = 3), 5),
        )
    }

    @Test
    fun `범위 밖 값은 고른 값이 있어도 범위 오류가 먼저다`() {
        assertEquals(
            DomainResult.Failure(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "perceivedExertion")),
            PerceivedExertionRule.apply(run(perceivedExertion = 3), 6),
        )
    }

    private fun run(perceivedExertion: Int?): RunRecord {
        val placement = RunCalendar.placementOf(startedAt, seoul)
        return RunRecord(
            id = runId,
            userId = runId,
            kind = RunKind.MAINTENANCE,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.STAGE,
                    goal = Goal(Axis.DURATION, durationMs = 1_200_000),
                    ladderId = runId,
                    stageNumber = 4,
                    assessmentConfiguration = null,
                    safetyLimitMs = null,
                ),
            mode = RunMode.PHONE,
            startedAt = startedAt,
            start =
                RunStartSnapshot(
                    runId = runId,
                    axis = Axis.DURATION,
                    targetDistanceMeters = null,
                    ladderId = runId,
                    currentStageNumber = 4,
                    selectedStageNumber = 4,
                    challengeStageNumber = null,
                    challengeGoal = null,
                    targetPace = null,
                    zoneId = seoul,
                    localDate = placement.localDate,
                    belongingWeek = placement.belongingWeek,
                    weightKg = 65.0,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                ),
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            tracking = Tracking.empty().copy(endedAt = startedAt.plusSeconds(1_200), elapsedMs = 1_200_000, movingMs = 1_200_000),
            report = report(perceivedExertion),
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    @Suppress("DEPRECATION")
    private fun report(perceivedExertion: Int?): Report =
        Report(
            perceivedExertion = perceivedExertion,
            inRangeTimeRatio = 0.9,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = null,
            passed = true,
            calories = null,
            targetDistanceMeasurement = null,
            recommendation = null,
            ruleVersion = "report-1.0.0",
            improvement = null,
            gapSource = null,
            elevationProfile = null,
        )
}
