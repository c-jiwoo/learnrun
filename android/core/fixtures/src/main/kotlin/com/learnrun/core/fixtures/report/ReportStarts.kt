package com.learnrun.core.fixtures.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeightSource
import java.util.UUID

/**
 * 009 판정 테스트용 시작 조건. 001 [RunStartSnapshot]에는 달리기 종류가 없어서 004가 채우는 방식대로 만든다.
 * 측정은 사다리·목표 페이스가 없고, 기록 도전은 `challengeGoal`·`challengeStageNumber`가 있다.
 */
object ReportStarts {
    val RUN_ID = Id(UUID.fromString("00000000-0000-4000-8000-000000009009"))
    val LADDER_ID = Id(UUID.fromString("00000000-0000-4000-8000-000000009010"))
    const val STAGE = 3

    /** RECORD 축 기록 도전 목표(5km 31:00). */
    val RECORD_CHALLENGE_GOAL =
        Goal(
            axis = Axis.RECORD,
            distanceMeters = ReportGoldenSamples.RECORD_DISTANCE_METERS,
            targetTimeMs = ReportGoldenSamples.RECORD_TARGET_TIME_MS,
        )

    fun start(
        kind: RunKind,
        axis: Axis = Axis.DISTANCE,
        targetPace: PaceRange? = if (kind == RunKind.ASSESSMENT) null else ReportGoldenSamples.DEFAULT_TARGET_PACE,
        targetDistanceMeters: Double? = if (axis == Axis.RECORD) ReportGoldenSamples.RECORD_DISTANCE_METERS else null,
        challengeGoal: Goal? = if (kind == RunKind.CHALLENGE) defaultChallengeGoal(axis) else null,
        weightKg: Double = 70.0,
        weightSource: WeightSource = WeightSource.PROFILE,
        runId: Id = RUN_ID,
    ): RunStartSnapshot {
        val placement = RunCalendar.placementOf(ReportGoldenSamples.CLOCK_INSTANT, ReportGoldenSamples.ZONE)
        val stageRun = kind.isStageRun
        return RunStartSnapshot(
            runId = runId,
            axis = axis,
            targetDistanceMeters = targetDistanceMeters,
            ladderId = if (stageRun) LADDER_ID else null,
            currentStageNumber = if (stageRun) STAGE else null,
            selectedStageNumber = if (stageRun) STAGE else null,
            challengeStageNumber = if (kind == RunKind.CHALLENGE) STAGE + 1 else null,
            challengeGoal = challengeGoal,
            targetPace = targetPace,
            zoneId = ReportGoldenSamples.ZONE,
            localDate = placement.localDate,
            belongingWeek = placement.belongingWeek,
            weightKg = weightKg,
            weightSource = weightSource,
            aiConsentId = null,
            trainingConsentId = null,
            autoPause = true,
        )
    }

    private fun defaultChallengeGoal(axis: Axis): Goal =
        when (axis) {
            Axis.RECORD -> RECORD_CHALLENGE_GOAL
            Axis.DURATION -> Goal(axis = Axis.DURATION, durationMs = 1_800_000)
            Axis.DISTANCE -> Goal(axis = Axis.DISTANCE, distanceMeters = 5_000.0)
            Axis.WEIGHT -> Goal(axis = Axis.WEIGHT)
        }
}
