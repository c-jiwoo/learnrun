package com.learnrun.core.data.db

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.CheckIn
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.HrLimitSource
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.model.run.WeightSource
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** Room 테스트용 run aggregate. Room은 epoch millis로 저장하므로 시각은 ms 단위로 맞춘다. */
object RunFixtures {
    val USER_ID = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    val LADDER_ID = Id(UUID.fromString("22222222-2222-4222-8222-222222222222"))
    val SIGNAL_ID = Id(UUID.fromString("33333333-3333-4333-8333-333333333333"))
    val START: Instant = Instant.parse("2026-10-19T09:00:00.123Z")
    val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")

    fun runId(n: Int): Id = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-%012d".format(n)))

    private fun at(seconds: Long): Instant = START.plusSeconds(seconds)

    private val pace = PaceRange(360.0, 420.0)

    fun startSnapshot(
        id: Id,
        kind: RunKind,
        startedAt: Instant = START,
    ): RunStartSnapshot {
        val placement = RunCalendar.placementOf(startedAt, SEOUL)
        val stage = kind.isStageRun
        return RunStartSnapshot(
            runId = id,
            axis = Axis.DISTANCE,
            targetDistanceMeters = null,
            ladderId = if (stage) LADDER_ID else null,
            currentStageNumber = if (stage) 3 else null,
            selectedStageNumber = if (stage) 3 else null,
            challengeStageNumber = if (kind == RunKind.CHALLENGE) 4 else null,
            challengeGoal = if (kind == RunKind.CHALLENGE) Goal(Axis.DISTANCE, distanceMeters = 4000.0) else null,
            targetPace = if (stage) pace else null,
            zoneId = placement.zoneId,
            localDate = placement.localDate,
            belongingWeek = placement.belongingWeek,
            weightKg = 65.0,
            weightSource = WeightSource.DEFAULT,
            aiConsentId = null,
            trainingConsentId = null,
            autoPause = true,
        )
    }

    /** 1.1.0 필드를 모두 채운 종료된 인터벌 run. */
    @Suppress("DEPRECATION")
    fun fullIntervalRun(id: Id = runId(1)): RunRecord {
        val completedTracking =
            Tracking(
                endedAt = at(1800),
                elapsedMs = 1_800_000,
                movingMs = 1_700_000,
                maxContinuousMovingMs = 900_000,
                durationGoalAchieved = null,
                distanceMeters = 4_200.5,
                averagePaceSecPerKm = 404.7,
                routePoints =
                    listOf(
                        RoutePoint(0, at(0), 37.5665, 126.978, 38.2, 4.0),
                        RoutePoint(1, at(5), 37.5666, 126.9781, null, 6.5),
                        RoutePoint(2, at(10), 37.5667, 126.9782, 39.0, 3.0),
                    ),
                splits = listOf(Split(0, 1000.0, 400_000, 400.0), Split(1, 1000.0, 410_000, 410.0), Split(2, 200.5, 80_000, null)),
                gapSplits = listOf(Split(0, 1000.0, 400_000, 395.0), Split(1, 1000.0, 410_000, 405.0)),
                cadenceSamples =
                    listOf(
                        CadenceSample(0, at(1), 165.0, CadenceSource.PHONE),
                        CadenceSample(1, at(2), 0.0, CadenceSource.WATCH),
                    ),
                stepCount = 5000,
                pauses = listOf(Pause(at(600), at(660), PauseKind.MANUAL), Pause(at(100), at(110), PauseKind.AUTO)),
                weather = listOf(WeatherHour(at(0), 3.2, 270.0)),
                heartRateSamples = listOf(HeartRateSample(0, at(1), 120, true, HeartRateSource.WATCH_LIVE)),
                fatigueSignals =
                    listOf(
                        FatigueSignal(
                            id = SIGNAL_ID,
                            kind = FatigueSignalKind.FATIGUE,
                            startedAt = at(900),
                            endedAt = at(960),
                            causes = listOf("PACE_DROP", "CADENCE_DROP"),
                            evidence = mapOf("paceDropPct" to 12.5, "cadenceDropPct" to 8.0),
                            sensitive = false,
                            spoken = true,
                            ruleVersion = "008-1",
                        ),
                    ),
                voiceLogs =
                    listOf(
                        VoiceLog(at(905), "fatigue.slow", "천천히 가요", SIGNAL_ID, metronomeRequested = true, ruleVersion = "c1"),
                        VoiceLog(at(300), "start", "출발해요", null, metronomeRequested = false, ruleVersion = "c1"),
                    ),
                intervals =
                    listOf(
                        Interval(
                            index = 0,
                            kind = IntervalKind.FAST,
                            plannedMs = 60_000,
                            targetPace = pace,
                            targetHeartRateMin = 140,
                            targetHeartRateMax = 160,
                            adjusted = true,
                            originalTargetPace = PaceRange(340.0, 380.0),
                            startedAt = at(120),
                            endedAt = at(180),
                            movingMs = 60_000,
                            averagePaceSecPerKm = 370.0,
                            inRangeTimeRatio = 0.8,
                            inHeartRateRangeRatio = null,
                            excluded = false,
                            excludedReason = null,
                        ),
                        Interval(
                            index = 1,
                            kind = IntervalKind.RECOVERY,
                            plannedMs = 90_000,
                            targetPace = null,
                            targetHeartRateMin = null,
                            targetHeartRateMax = null,
                            adjusted = false,
                            originalTargetPace = null,
                            startedAt = at(180),
                            endedAt = null,
                            movingMs = null,
                            averagePaceSecPerKm = null,
                            inRangeTimeRatio = null,
                            inHeartRateRangeRatio = null,
                            excluded = true,
                            excludedReason = IntervalExcludedReason.APP_GAP,
                        ),
                    ),
                trackingEndReason = TrackingEndReason.GOAL,
                segments =
                    listOf(
                        TrackSegment(0, TrackSegmentKind.SIGNAL_LOST, at(200), at(230), null, null, announced = false),
                        TrackSegment(1, TrackSegmentKind.HEADWIND, at(400), at(500), 182.5, 4.1, announced = true),
                    ),
                completed = true,
                goalCompletedAt = at(1700),
                cadenceValid = false,
                trackingRuleVersion = "006-1.1",
                intervalSummary =
                    IntervalSummary(
                        variant = IntervalVariant.DEFAULT,
                        source = IntervalSource.PLACEMENT,
                        stageTargetPace = pace,
                        maxHeartRate = 190,
                        maxHeartRateEstimated = true,
                        plannedWorkSegments = 6,
                        finishedWorkSegments = 5,
                        completed = true,
                        fastAverageRatio = 0.75,
                        recoveryAverageRatio = null,
                        judgeable = true,
                        passed = false,
                        adjustmentCount = 2,
                        adjustments =
                            listOf(
                                IntervalAdjustment(at(905), IntervalAdjustmentReason.FATIGUE, SIGNAL_ID, 3, pace, PaceRange(380.0, 440.0)),
                                IntervalAdjustment(at(1000), IntervalAdjustmentReason.OVERLOAD, SIGNAL_ID, 4, null, null),
                            ),
                        finishSuggestedAt = null,
                        ruleVersion = "007-1",
                    ),
                fatigueEvaluation =
                    FatigueEvaluation(
                        ruleVersion = "008-1",
                        evaluated = false,
                        notEvaluatedReason = FatigueNotEvaluatedReason.TOO_SHORT,
                        sensitive = true,
                        sensitiveReasons = setOf(SensitiveReason.CHECKIN_PAIN, SensitiveReason.PREV_RPE_HIGH),
                        cadenceAvailable = false,
                        gapAvailable = true,
                        hrLimitBpm = 175,
                        hrLimitSource = HrLimitSource.BIRTH_YEAR,
                        decouplingPct = 4.2,
                        driftDetected = false,
                        overloadTotalMs = 30_000,
                        liveEvaluated = true,
                        evaluatedAt = at(1801),
                    ),
            )
        return RunRecord(
            id = id,
            userId = USER_ID,
            kind = RunKind.INTERVAL,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, Goal(Axis.DISTANCE, distanceMeters = 4000.0), LADDER_ID, 3, null, null),
            mode = RunMode.PHONE,
            startedAt = START,
            start = startSnapshot(id, RunKind.INTERVAL),
            phonePosition = PhonePosition.ARMBAND,
            checkIn = CheckIn(id, pain = true, painArea = null, painAreas = listOf("KNEE", "ANKLE"), fatigue = 3, recordedAt = at(-60)),
            tracking = completedTracking,
            report =
                Report(
                    perceivedExertion = 4,
                    inRangeTimeRatio = null,
                    splitPaceVariationSecPerKm = null,
                    splitPaceCv = 0.031,
                    passed = false,
                    calories = CalorieEstimate(id, 65.0, WeightSource.DEFAULT, 1_700_000, 404.7, "met-1", 312.4, at(1900)),
                    targetDistanceMeasurement = TargetDistanceMeasurement(id, 4000.0, 1_600_000, at(1700), at(1900), "009-1"),
                    recommendation = Recommendation(RecommendationKind.MAINTENANCE, "fatigue", null, null),
                    ruleVersion = "009-1",
                    improvement = Improvement(ImprovementKind.FATIGUE, "improve.fatigue", mapOf("dropPct" to 12.5)),
                    gapSource = GapSource.DEM,
                    elevationProfile =
                        ElevationProfile(
                            "copernicus-glo30",
                            listOf(ElevationPoint(0.0, 38.0), ElevationPoint(10.0, null), ElevationPoint(20.0, 39.5)),
                            at(1900),
                        ),
                ),
            judgement = Judgement(JudgementStatus.FAILED, at(1950), promotionApplied = false, stageRunRecognized = true),
            syncState = SyncState.PENDING,
            supplementedGroups = setOf(TrackingSupplementGroup.GAP, TrackingSupplementGroup.FATIGUE),
        )
    }

    /** 출발 직후 측정 run. 목록은 비고 nullable 값은 모두 null이다. */
    fun freshAssessmentRun(
        id: Id = runId(2),
        startedAt: Instant = START,
    ): RunRecord =
        RunRecord(
            id = id,
            userId = USER_ID,
            kind = RunKind.ASSESSMENT,
            goalSnapshot =
                GoalSnapshot(
                    GoalSnapshotKind.ASSESSMENT,
                    goal = null,
                    ladderId = null,
                    stageNumber = null,
                    assessmentConfiguration = com.learnrun.core.domain.model.stage.AssessmentConfiguration.COMFORTABLE,
                    safetyLimitMs = 1_800_000,
                ),
            mode = RunMode.WATCH,
            startedAt = startedAt,
            start = startSnapshot(id, RunKind.ASSESSMENT, startedAt).copy(autoPause = null),
            phonePosition = null,
            checkIn = null,
            tracking = Tracking.empty(),
            report = null,
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
}
