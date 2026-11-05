package com.learnrun.core.data.records

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.DurationAxisDetail
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordCalories
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordVerdictRule
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.records.RunCadenceSummary
import com.learnrun.core.domain.records.TargetDistanceState
import com.learnrun.core.domain.report.judge.PaceJudgementChartBuilder
import com.learnrun.core.domain.watch.HeartRatePolicy

/**
 * 소유 spec의 저장값만 조합한다. 판정·칼로리·보상 계산은 호출하지 않는다.
 * 판정 그래프(009 FR-041)만 저장된 경로에서 다시 그린다. 판정 값은 바꾸지 않고, 그 기록의 규칙 버전으로 그린다.
 */
class RecordDetailAssembler {
    fun assemble(
        run: RunRecord,
        cadence: RunCadenceSummary?,
        assessment: RecordAssessment?,
        feedback: FeedbackView,
        xpEntries: List<RecordXpEntry>?,
    ): RecordDetail {
        val tracking = run.tracking
        val report = run.report
        val measurement = report?.targetDistanceMeasurement
        val targetDistance =
            if (run.start.axis == Axis.RECORD) {
                when {
                    report == null -> TargetDistanceState.Calculating
                    measurement != null -> TargetDistanceState.Measured(measurement.movingMs)
                    else -> TargetDistanceState.Incomplete
                }
            } else {
                null
            }
        return RecordDetail(
            runId = run.id,
            startedAt = run.startedAt,
            kind = run.kind,
            startConditions = run.start,
            goalSnapshot = run.goalSnapshot,
            distanceMeters = tracking.distanceMeters,
            elapsedMs = tracking.elapsedMs,
            movingMs = tracking.movingMs,
            averagePaceSecPerKm = tracking.averagePaceSecPerKm,
            splits = tracking.splits,
            stepCount = tracking.stepCount,
            cadence = cadence,
            calories = RecordCalories(report?.calories?.caloriesKcal, report?.calories?.weightSource ?: run.start.weightSource),
            durationAxis =
                if (run.start.axis == Axis.DURATION) {
                    DurationAxisDetail(tracking.movingMs, tracking.maxContinuousMovingMs, tracking.durationGoalAchieved)
                } else {
                    null
                },
            report = report,
            judgement = run.judgement,
            verdict =
                RecordVerdictRule.verdict(
                    kind = run.kind,
                    judgementStatus = run.judgement.status,
                    reportPresent = report != null,
                    reportPassed = report?.passed,
                    intervalPassed = tracking.intervalSummary?.passed,
                ),
            targetDistance = targetDistance,
            feedback = feedback,
            xpEntries = xpEntries.orEmpty(),
            assessment = assessment,
            notUploaded = run.syncState != SyncState.SYNCED,
            xpAvailable = xpEntries != null,
            heartRateSparse = HeartRatePolicy.hasSparseSamples(tracking.heartRateSamples.orEmpty()),
            paceChart =
                report?.takeIf { it.inRangeTimeRatio != null }?.let {
                    PaceJudgementChartBuilder.build(run.start, tracking, it.elevationProfile, kind = run.kind, ruleVersion = it.ruleVersion)
                },
        )
    }
}
