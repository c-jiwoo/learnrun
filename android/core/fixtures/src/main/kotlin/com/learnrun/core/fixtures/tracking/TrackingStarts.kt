package com.learnrun.core.fixtures.tracking

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.port.StartRequest
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * 006 테스트·debug 시작용 시작 요청과 시작 조건. 005 시작 화면이 만들 값을 흉내 낸다.
 * 기본 목표 페이스는 quickstart의 7:00~7:30/km다.
 */
object TrackingStarts {
    val TARGET_PACE = PaceRange(fastSecPerKm = 420.0, slowSecPerKm = 450.0)
    val LADDER_ID = Id(UUID.fromString("6f0c2c1e-5a43-4b5e-9b3f-0d6a1c0e0006"))
    val RUN_ID = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000006"))

    /** 기록 유지 25분(시간 축). */
    fun maintenance25Min(
        startedAt: Instant = TrackReplaySource.DEFAULT_START,
        runId: Id = RUN_ID,
        autoPause: Boolean = true,
        targetPace: PaceRange? = TARGET_PACE,
        mode: RunMode = RunMode.PHONE,
        weather: List<WeatherHour> = emptyList(),
    ): StartRequest =
        stage(Goal(Axis.DURATION, durationMs = 25 * 60_000L), RunKind.MAINTENANCE, startedAt, runId, autoPause, targetPace, mode, weather)

    /** 거리 축 5km. */
    fun distance5Km(
        startedAt: Instant = TrackReplaySource.DEFAULT_START,
        runId: Id = RUN_ID,
        autoPause: Boolean = true,
        targetPace: PaceRange? = TARGET_PACE,
        mode: RunMode = RunMode.PHONE,
        weather: List<WeatherHour> = emptyList(),
    ): StartRequest =
        stage(Goal(Axis.DISTANCE, distanceMeters = 5_000.0), RunKind.MAINTENANCE, startedAt, runId, autoPause, targetPace, mode, weather)

    /** 첫 측정. 목표 페이스가 없다. */
    fun firstAssessment(
        startedAt: Instant = TrackReplaySource.DEFAULT_START,
        runId: Id = RUN_ID,
        autoPause: Boolean = true,
        safetyLimitMs: Long = 90 * 60_000L,
    ): StartRequest {
        val goal = Goal(Axis.DURATION, durationMs = 20 * 60_000L)
        return StartRequest(
            runId = runId,
            kind = RunKind.ASSESSMENT,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.ASSESSMENT,
                    goal = goal,
                    ladderId = null,
                    stageNumber = null,
                    assessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
                    safetyLimitMs = safetyLimitMs,
                ),
            mode = RunMode.PHONE,
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            autoPause = autoPause,
            startSnapshot = snapshot(runId, startedAt, Axis.DURATION, null, null, null, autoPause),
        )
    }

    fun stage(
        goal: Goal,
        kind: RunKind,
        startedAt: Instant,
        runId: Id,
        autoPause: Boolean,
        targetPace: PaceRange?,
        mode: RunMode,
        weather: List<WeatherHour>,
    ): StartRequest =
        StartRequest(
            runId = runId,
            kind = kind,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.STAGE,
                    goal = goal,
                    ladderId = LADDER_ID,
                    stageNumber = 3,
                    assessmentConfiguration = null,
                    safetyLimitMs = null,
                ),
            mode = mode,
            phonePosition = if (mode == RunMode.PHONE) PhonePosition.POCKET else null,
            checkIn = null,
            autoPause = autoPause,
            weather = weather,
            startSnapshot =
                snapshot(
                    runId,
                    startedAt,
                    goal.axis,
                    goal.distanceMeters?.takeIf { goal.axis == Axis.RECORD },
                    LADDER_ID,
                    targetPace,
                    autoPause,
                ),
        )

    fun snapshot(
        runId: Id,
        startedAt: Instant,
        axis: Axis,
        targetDistanceMeters: Double?,
        ladderId: Id?,
        targetPace: PaceRange?,
        autoPause: Boolean,
        zoneId: ZoneId = ZoneId.of("Asia/Seoul"),
    ): RunStartSnapshot {
        val placement = RunCalendar.placementOf(startedAt, zoneId)
        return RunStartSnapshot(
            runId = runId,
            axis = axis,
            targetDistanceMeters = targetDistanceMeters,
            ladderId = ladderId,
            currentStageNumber = ladderId?.let { 3 },
            selectedStageNumber = ladderId?.let { 3 },
            challengeStageNumber = null,
            challengeGoal = null,
            targetPace = targetPace,
            zoneId = zoneId,
            localDate = placement.localDate,
            belongingWeek = placement.belongingWeek,
            weightKg = RunStartSnapshot.DEFAULT_WEIGHT_KG,
            weightSource = WeightSource.DEFAULT,
            aiConsentId = null,
            trainingConsentId = null,
            autoPause = autoPause,
        )
    }
}
