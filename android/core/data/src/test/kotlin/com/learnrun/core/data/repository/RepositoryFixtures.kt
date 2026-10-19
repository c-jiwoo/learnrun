package com.learnrun.core.data.repository

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import java.time.Instant
import java.util.UUID

/** repository 테스트 입력. 시각은 Room에 맞춰 ms 단위다. */
object RepositoryFixtures {
    val WATCH_RUN_ID = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))

    fun maintenanceStart(
        runId: Id?,
        startedAt: Instant = RunFixtures.START,
        snapshotRunId: Id = runId ?: WATCH_RUN_ID,
        withSnapshot: Boolean = true,
    ): StartRequest =
        StartRequest(
            runId = runId,
            kind = RunKind.MAINTENANCE,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.STAGE,
                    goal = Goal(Axis.DISTANCE, distanceMeters = 3000.0),
                    ladderId = RunFixtures.LADDER_ID,
                    stageNumber = 3,
                    assessmentConfiguration = null,
                    safetyLimitMs = null,
                ),
            mode = RunMode.PHONE,
            phonePosition = PhonePosition.ARMBAND,
            checkIn = CheckInInput(pain = false, painAreas = emptyList(), fatigue = 2, recordedAt = startedAt.minusSeconds(60)),
            autoPause = true,
            startedAt = startedAt,
            startSnapshot = if (withSnapshot) RunFixtures.startSnapshot(snapshotRunId, RunKind.MAINTENANCE, startedAt) else null,
        )

    fun progressPatch(seconds: Long = 60): TrackingPatch =
        TrackingPatch(
            elapsedMs = seconds * 1000,
            movingMs = seconds * 1000,
            maxContinuousMovingMs = null,
            durationGoalAchieved = null,
            distanceMeters = seconds * 2.5,
            averagePaceSecPerKm = 400.0,
            stepCount = seconds * 3,
            splits = listOf(Split(0, seconds * 2.5, seconds * 1000, 400.0)),
            trackingRuleVersion = "006-1",
        )

    fun finished(startedAt: Instant = RunFixtures.START): TrackingResult =
        TrackingResult(
            Tracking.empty().copy(
                endedAt = startedAt.plusSeconds(1200),
                elapsedMs = 1_200_000,
                movingMs = 1_150_000,
                distanceMeters = 3000.0,
                averagePaceSecPerKm = 383.333,
                splits =
                    listOf(
                        Split(0, 1000.0, 380_000, 380.0),
                        Split(1, 1000.0, 385_000, 385.0),
                        Split(2, 1000.0, 385_000, 385.0),
                    ),
                stepCount = 3600,
                trackingEndReason = TrackingEndReason.GOAL,
                completed = true,
                goalCompletedAt = startedAt.plusSeconds(1190),
                trackingRuleVersion = "006-1",
            ),
        )

    fun report(): ReportResult =
        ReportResult(
            @Suppress("DEPRECATION")
            Report(
                perceivedExertion = 3,
                inRangeTimeRatio = 0.8,
                splitPaceVariationSecPerKm = null,
                splitPaceCv = 0.01,
                passed = true,
                calories = null,
                targetDistanceMeasurement = null,
                recommendation = null,
                ruleVersion = "009-1",
                improvement = null,
                gapSource = null,
                elevationProfile = null,
            ),
        )
}
