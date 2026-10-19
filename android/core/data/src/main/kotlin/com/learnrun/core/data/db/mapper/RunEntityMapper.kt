package com.learnrun.core.data.db.mapper

import com.learnrun.core.data.db.entity.run.CheckInEntity
import com.learnrun.core.data.db.entity.run.GoalSnapshotColumns
import com.learnrun.core.data.db.entity.run.JudgementColumns
import com.learnrun.core.data.db.entity.run.RecommendationColumns
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.entity.run.RunCadenceSampleEntity
import com.learnrun.core.data.db.entity.run.RunCalorieEstimateEntity
import com.learnrun.core.data.db.entity.run.RunElevationProfileEntity
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.data.db.entity.run.RunFatigueEvaluationEntity
import com.learnrun.core.data.db.entity.run.RunHeartRateSampleEntity
import com.learnrun.core.data.db.entity.run.RunIntervalAdjustmentEntity
import com.learnrun.core.data.db.entity.run.RunIntervalEntity
import com.learnrun.core.data.db.entity.run.RunIntervalSummaryEntity
import com.learnrun.core.data.db.entity.run.RunPauseEntity
import com.learnrun.core.data.db.entity.run.RunReportColumns
import com.learnrun.core.data.db.entity.run.RunRoutePointEntity
import com.learnrun.core.data.db.entity.run.RunSegmentEntity
import com.learnrun.core.data.db.entity.run.RunSignalEntity
import com.learnrun.core.data.db.entity.run.RunSplitEntity
import com.learnrun.core.data.db.entity.run.RunStartColumns
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.entity.run.RunTargetDistanceMeasurementEntity
import com.learnrun.core.data.db.entity.run.RunTrackingColumns
import com.learnrun.core.data.db.entity.run.RunVoiceLogEntity
import com.learnrun.core.data.db.entity.run.RunWeatherEntity
import com.learnrun.core.data.db.entity.run.SplitKind
import com.learnrun.core.data.db.entity.toColumns
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.CheckIn
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.model.run.WeatherHour
import java.util.UUID

// RunRecord ↔ Room aggregate. Room 값은 앱이 검증해 넣은 값이라 읽을 때 다시 검증하지 않는다.

/** [sync]는 도메인 모델에 없는 동기화 메타데이터다. 기존 행을 고칠 때는 저장된 값을 넘긴다. */
fun RunRecord.toAggregate(sync: RunSyncColumns = RunSyncColumns.NEW): RunAggregate {
    val runId = id.toString()
    return RunAggregate(
        run =
            RunEntity(
                id = runId,
                userId = userId.toString(),
                kind = kind,
                mode = mode,
                startedAt = startedAt,
                phonePosition = phonePosition,
                goalSnapshot = goalSnapshot.toColumns(),
                start = start.toColumns(),
                tracking = tracking.toColumns(),
                report = report?.toColumns() ?: RunReportColumns.NONE,
                judgement = judgement.toColumns(),
                syncState = syncState,
                supplementedGroups = supplementedGroups,
                sync = sync,
            ),
        checkIn = checkIn?.toEntity(),
        routePoints = tracking.routePoints.map { it.toEntity(runId) },
        splits =
            tracking.splits.map { it.toEntity(runId, SplitKind.SPLIT) } +
                tracking.gapSplits.map { it.toEntity(runId, SplitKind.GAP) },
        cadenceSamples = tracking.cadenceSamples.map { RunCadenceSampleEntity(runId, it.seq, it.at, it.spm, it.source) },
        heartRateSamples =
            tracking.heartRateSamples.orEmpty().map { RunHeartRateSampleEntity(runId, it.seq, it.at, it.bpm, it.trusted, it.source) },
        pauses = tracking.pauses.mapIndexed { i, it -> RunPauseEntity(runId, i, it.startedAt, it.endedAt, it.kind) },
        weather = tracking.weather.mapIndexed { i, it -> RunWeatherEntity(runId, i, it.at, it.windSpeedMps, it.windDirectionDegrees) },
        segments =
            tracking.segments.map {
                RunSegmentEntity(runId, it.seq, it.kind, it.startedAt, it.endedAt, it.headingDegrees, it.headwindMps, it.announced)
            },
        signals = tracking.fatigueSignals.mapIndexed { i, it -> it.toEntity(runId, i) },
        voiceLogs =
            tracking.voiceLogs.mapIndexed { i, it ->
                RunVoiceLogEntity(
                    runId,
                    i,
                    it.at,
                    it.phraseKey,
                    it.text,
                    it.triggerSignalId?.toString(),
                    it.metronomeRequested,
                    it.ruleVersion,
                )
            },
        intervals = tracking.intervals.orEmpty().map { it.toEntity(runId) },
        calorieEstimate = report?.calories?.toEntity(),
        targetDistanceMeasurement =
            report?.targetDistanceMeasurement?.let {
                RunTargetDistanceMeasurementEntity(
                    runId,
                    it.targetDistanceMeters,
                    it.movingMs,
                    it.reachedAt,
                    it.calculatedAt,
                    it.ruleVersion,
                )
            },
        intervalSummary = tracking.intervalSummary?.toEntity(runId),
        intervalAdjustments =
            tracking.intervalSummary
                ?.adjustments
                .orEmpty()
                .mapIndexed { i, it ->
                    RunIntervalAdjustmentEntity(
                        runId,
                        i,
                        it.at,
                        it.reason,
                        it.signalId.toString(),
                        it.segmentIndex,
                        it.fromPace?.toColumns(),
                        it.toPace?.toColumns(),
                    )
                },
        fatigueEvaluation = tracking.fatigueEvaluation?.toEntity(runId),
        elevationProfile = report?.elevationProfile?.let { RunElevationProfileEntity(runId, it.dataset, it.points, it.fetchedAt) },
    )
}

fun RunAggregate.toDomain(): RunRecord {
    val runId = run.id.toId()
    return RunRecord(
        id = runId,
        userId = run.userId.toId(),
        kind = run.kind,
        goalSnapshot = run.goalSnapshot.toDomain(),
        mode = run.mode,
        startedAt = run.startedAt,
        start = run.start.toDomain(runId),
        phonePosition = run.phonePosition,
        checkIn = checkIn?.toDomain(),
        tracking = toTracking(),
        report = toReport(runId),
        judgement = run.judgement.toDomain(),
        syncState = run.syncState,
        supplementedGroups = run.supplementedGroups,
    )
}

internal fun String.toId(): Id = Id(UUID.fromString(this))

private fun GoalSnapshot.toColumns() =
    GoalSnapshotColumns(kind, goal?.toColumns(), ladderId?.toString(), stageNumber, assessmentConfiguration, safetyLimitMs)

private fun GoalSnapshotColumns.toDomain() =
    GoalSnapshot(kind, goal?.toDomain(), ladderId?.toId(), stageNumber, assessmentConfiguration, safetyLimitMs)

private fun RunStartSnapshot.toColumns() =
    RunStartColumns(
        axis = axis,
        targetDistanceMeters = targetDistanceMeters,
        ladderId = ladderId?.toString(),
        currentStageNumber = currentStageNumber,
        selectedStageNumber = selectedStageNumber,
        challengeStageNumber = challengeStageNumber,
        challengeGoal = challengeGoal?.toColumns(),
        targetPace = targetPace?.toColumns(),
        zoneId = zoneId,
        localDate = localDate,
        belongingWeek = belongingWeek,
        weightKg = weightKg,
        weightSource = weightSource,
        aiConsentId = aiConsentId?.toString(),
        trainingConsentId = trainingConsentId?.toString(),
        autoPause = autoPause,
    )

private fun RunStartColumns.toDomain(runId: Id) =
    RunStartSnapshot(
        runId = runId,
        axis = axis,
        targetDistanceMeters = targetDistanceMeters,
        ladderId = ladderId?.toId(),
        currentStageNumber = currentStageNumber,
        selectedStageNumber = selectedStageNumber,
        challengeStageNumber = challengeStageNumber,
        challengeGoal = challengeGoal?.toDomain(),
        targetPace = targetPace?.toDomain(),
        zoneId = zoneId,
        localDate = localDate,
        belongingWeek = belongingWeek,
        weightKg = weightKg,
        weightSource = weightSource,
        aiConsentId = aiConsentId?.toId(),
        trainingConsentId = trainingConsentId?.toId(),
        autoPause = autoPause,
    )

private fun Tracking.toColumns() =
    RunTrackingColumns(
        endedAt = endedAt,
        elapsedMs = elapsedMs,
        movingMs = movingMs,
        maxContinuousMovingMs = maxContinuousMovingMs,
        durationGoalAchieved = durationGoalAchieved,
        distanceMeters = distanceMeters,
        averagePaceSecPerKm = averagePaceSecPerKm,
        stepCount = stepCount,
        trackingEndReason = trackingEndReason,
        heartRateCollected = heartRateSamples != null,
        intervalsPresent = intervals != null,
        completed = completed,
        goalCompletedAt = goalCompletedAt,
        cadenceValid = cadenceValid,
        trackingRuleVersion = trackingRuleVersion,
    )

private fun RunAggregate.toTracking(): Tracking {
    val columns = run.tracking
    return Tracking(
        endedAt = columns.endedAt,
        elapsedMs = columns.elapsedMs,
        movingMs = columns.movingMs,
        maxContinuousMovingMs = columns.maxContinuousMovingMs,
        durationGoalAchieved = columns.durationGoalAchieved,
        distanceMeters = columns.distanceMeters,
        averagePaceSecPerKm = columns.averagePaceSecPerKm,
        routePoints =
            routePoints.sortedBy { it.seq }.map {
                RoutePoint(it.seq, it.at, it.latitude, it.longitude, it.altitudeMeters, it.accuracyMeters)
            },
        splits = splits.filter { it.kind == SplitKind.SPLIT }.sortedBy { it.index }.map { it.toDomain() },
        gapSplits = splits.filter { it.kind == SplitKind.GAP }.sortedBy { it.index }.map { it.toDomain() },
        cadenceSamples = cadenceSamples.sortedBy { it.seq }.map { CadenceSample(it.seq, it.at, it.spm, it.source) },
        stepCount = columns.stepCount,
        pauses = pauses.sortedBy { it.position }.map { Pause(it.startedAt, it.endedAt, it.kind) },
        weather = weather.sortedBy { it.position }.map { WeatherHour(it.at, it.windSpeedMps, it.windDirectionDegrees) },
        heartRateSamples =
            if (columns.heartRateCollected) {
                heartRateSamples.sortedBy { it.seq }.map { HeartRateSample(it.seq, it.at, it.bpm, it.trusted, it.source) }
            } else {
                null
            },
        fatigueSignals = signals.sortedBy { it.position }.map { it.toDomain() },
        voiceLogs =
            voiceLogs.sortedBy { it.position }.map {
                VoiceLog(it.at, it.phraseKey, it.text, it.triggerSignalId?.toId(), it.metronomeRequested, it.ruleVersion)
            },
        intervals = if (columns.intervalsPresent) intervals.sortedBy { it.index }.map { it.toDomain() } else null,
        trackingEndReason = columns.trackingEndReason,
        segments =
            segments.sortedBy { it.seq }.map {
                TrackSegment(it.seq, it.kind, it.startedAt, it.endedAt, it.headingDegrees, it.headwindMps, it.announced)
            },
        completed = columns.completed,
        goalCompletedAt = columns.goalCompletedAt,
        cadenceValid = columns.cadenceValid,
        trackingRuleVersion = columns.trackingRuleVersion,
        intervalSummary = intervalSummary?.toDomain(intervalAdjustments),
        fatigueEvaluation = fatigueEvaluation?.toDomain(),
    )
}

@Suppress("DEPRECATION")
private fun Report.toColumns() =
    RunReportColumns(
        ruleVersion = ruleVersion,
        perceivedExertion = perceivedExertion,
        inRangeTimeRatio = inRangeTimeRatio,
        splitPaceVariationSecPerKm = splitPaceVariationSecPerKm,
        passed = passed,
        recommendation = recommendation?.let { RecommendationColumns(it.kind, it.reason, it.userChoice, it.chosenAt) },
        splitPaceCv = splitPaceCv,
        improvement = improvement,
        gapSource = gapSource,
    )

private fun RunAggregate.toReport(runId: Id): Report? {
    val columns = run.report
    val ruleVersion = columns.ruleVersion ?: return null
    return Report(
        perceivedExertion = columns.perceivedExertion,
        inRangeTimeRatio = columns.inRangeTimeRatio,
        splitPaceVariationSecPerKm = columns.splitPaceVariationSecPerKm,
        splitPaceCv = columns.splitPaceCv,
        passed = columns.passed,
        calories =
            calorieEstimate?.let {
                CalorieEstimate(
                    runId,
                    it.weightKg,
                    it.weightSource,
                    it.movingMs,
                    it.paceSecPerKm,
                    it.metVersion,
                    it.caloriesKcal,
                    it.calculatedAt,
                )
            },
        targetDistanceMeasurement =
            targetDistanceMeasurement?.let {
                TargetDistanceMeasurement(runId, it.targetDistanceMeters, it.movingMs, it.reachedAt, it.calculatedAt, it.ruleVersion)
            },
        recommendation = columns.recommendation?.let { Recommendation(it.kind, it.reason, it.userChoice, it.chosenAt) },
        ruleVersion = ruleVersion,
        improvement = columns.improvement,
        gapSource = columns.gapSource,
        elevationProfile = elevationProfile?.let { ElevationProfile(it.dataset, it.points, it.fetchedAt) },
    )
}

private fun Judgement.toColumns() = JudgementColumns(status, finalizedAt, promotionApplied, stageRunRecognized)

private fun JudgementColumns.toDomain() = Judgement(status, finalizedAt, promotionApplied, stageRunRecognized)

@Suppress("DEPRECATION")
private fun CheckIn.toEntity() = CheckInEntity(runId.toString(), pain, painArea, painAreas, fatigue, recordedAt)

private fun CheckInEntity.toDomain() = CheckIn.read(runId.toId(), pain, painArea, painAreas, fatigue, recordedAt)

private fun RoutePoint.toEntity(runId: String) = RunRoutePointEntity(runId, seq, at, latitude, longitude, altitudeMeters, accuracyMeters)

private fun Split.toEntity(
    runId: String,
    kind: SplitKind,
) = RunSplitEntity(runId, kind, index, distanceMeters, movingMs, paceSecPerKm)

private fun RunSplitEntity.toDomain() = Split(index, distanceMeters, movingMs, paceSecPerKm)

private fun FatigueSignal.toEntity(
    runId: String,
    position: Int,
) = RunSignalEntity(runId, id.toString(), position, kind, startedAt, endedAt, causes, evidence, sensitive, spoken, ruleVersion)

private fun RunSignalEntity.toDomain() =
    FatigueSignal(id.toId(), kind, startedAt, endedAt, causes, evidence, sensitive, spoken, ruleVersion)

private fun Interval.toEntity(runId: String) =
    RunIntervalEntity(
        runId = runId,
        index = index,
        kind = kind,
        plannedMs = plannedMs,
        targetPace = targetPace?.toColumns(),
        targetHeartRateMin = targetHeartRateMin,
        targetHeartRateMax = targetHeartRateMax,
        adjusted = adjusted,
        originalTargetPace = originalTargetPace?.toColumns(),
        startedAt = startedAt,
        endedAt = endedAt,
        movingMs = movingMs,
        averagePaceSecPerKm = averagePaceSecPerKm,
        inRangeTimeRatio = inRangeTimeRatio,
        inHeartRateRangeRatio = inHeartRateRangeRatio,
        excluded = excluded,
        excludedReason = excludedReason,
    )

private fun RunIntervalEntity.toDomain() =
    Interval(
        index = index,
        kind = kind,
        plannedMs = plannedMs,
        targetPace = targetPace?.toDomain(),
        targetHeartRateMin = targetHeartRateMin,
        targetHeartRateMax = targetHeartRateMax,
        adjusted = adjusted,
        originalTargetPace = originalTargetPace?.toDomain(),
        startedAt = startedAt,
        endedAt = endedAt,
        movingMs = movingMs,
        averagePaceSecPerKm = averagePaceSecPerKm,
        inRangeTimeRatio = inRangeTimeRatio,
        inHeartRateRangeRatio = inHeartRateRangeRatio,
        excluded = excluded,
        excludedReason = excludedReason,
    )

private fun CalorieEstimate.toEntity() =
    RunCalorieEstimateEntity(runId.toString(), weightKg, weightSource, movingMs, paceSecPerKm, metVersion, caloriesKcal, calculatedAt)

private fun IntervalSummary.toEntity(runId: String) =
    RunIntervalSummaryEntity(
        runId = runId,
        variant = variant,
        source = source,
        stageTargetPace = stageTargetPace.toColumns(),
        maxHeartRate = maxHeartRate,
        maxHeartRateEstimated = maxHeartRateEstimated,
        plannedWorkSegments = plannedWorkSegments,
        finishedWorkSegments = finishedWorkSegments,
        completed = completed,
        fastAverageRatio = fastAverageRatio,
        recoveryAverageRatio = recoveryAverageRatio,
        judgeable = judgeable,
        passed = passed,
        adjustmentCount = adjustmentCount,
        finishSuggestedAt = finishSuggestedAt,
        ruleVersion = ruleVersion,
    )

private fun RunIntervalSummaryEntity.toDomain(adjustments: List<RunIntervalAdjustmentEntity>) =
    IntervalSummary(
        variant = variant,
        source = source,
        stageTargetPace = stageTargetPace.toDomain(),
        maxHeartRate = maxHeartRate,
        maxHeartRateEstimated = maxHeartRateEstimated,
        plannedWorkSegments = plannedWorkSegments,
        finishedWorkSegments = finishedWorkSegments,
        completed = completed,
        fastAverageRatio = fastAverageRatio,
        recoveryAverageRatio = recoveryAverageRatio,
        judgeable = judgeable,
        passed = passed,
        adjustmentCount = adjustmentCount,
        adjustments =
            adjustments.sortedBy { it.position }.map {
                IntervalAdjustment(it.at, it.reason, it.signalId.toId(), it.segmentIndex, it.fromPace?.toDomain(), it.toPace?.toDomain())
            },
        finishSuggestedAt = finishSuggestedAt,
        ruleVersion = ruleVersion,
    )

private fun FatigueEvaluation.toEntity(runId: String) =
    RunFatigueEvaluationEntity(
        runId = runId,
        ruleVersion = ruleVersion,
        evaluated = evaluated,
        notEvaluatedReason = notEvaluatedReason,
        sensitive = sensitive,
        sensitiveReasons = sensitiveReasons,
        cadenceAvailable = cadenceAvailable,
        gapAvailable = gapAvailable,
        hrLimitBpm = hrLimitBpm,
        hrLimitSource = hrLimitSource,
        decouplingPct = decouplingPct,
        driftDetected = driftDetected,
        overloadTotalMs = overloadTotalMs,
        liveEvaluated = liveEvaluated,
        evaluatedAt = evaluatedAt,
    )

private fun RunFatigueEvaluationEntity.toDomain() =
    FatigueEvaluation(
        ruleVersion = ruleVersion,
        evaluated = evaluated,
        notEvaluatedReason = notEvaluatedReason,
        sensitive = sensitive,
        sensitiveReasons = sensitiveReasons,
        cadenceAvailable = cadenceAvailable,
        gapAvailable = gapAvailable,
        hrLimitBpm = hrLimitBpm,
        hrLimitSource = hrLimitSource,
        decouplingPct = decouplingPct,
        driftDetected = driftDetected,
        overloadTotalMs = overloadTotalMs,
        liveEvaluated = liveEvaluated,
        evaluatedAt = evaluatedAt,
    )
