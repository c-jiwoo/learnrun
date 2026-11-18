package com.learnrun.core.data.records

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.records.DurationAxisDetail
import com.learnrun.core.domain.records.FixedTimeDistanceState
import com.learnrun.core.domain.records.HoldDistanceDetail
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordCalories
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordVerdictRule
import com.learnrun.core.domain.records.RecordXpEntry
import com.learnrun.core.domain.records.RunCadenceSummary
import com.learnrun.core.domain.records.TargetDistanceState
import com.learnrun.core.domain.report.RunResultSummary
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
        val start = run.start
        val measurement = report?.targetDistanceMeasurement
        val targetDistance =
            if (RecordJourneyAxis.measuresTargetDistance(start)) {
                when {
                    report == null -> TargetDistanceState.Calculating
                    measurement != null -> TargetDistanceState.Measured(measurement.movingMs)
                    else -> TargetDistanceState.Incomplete
                }
            } else {
                null
            }
        return RecordDetail(
            resultSummary = RunResultSummary.from(run),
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
                if (RecordJourneyAxis.isFixedDuration(start)) {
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
                ),
            targetDistance = targetDistance,
            feedback = feedback,
            fixedTimeDistance =
                if (start.journeyKind == JourneyKind.EXTEND) {
                    val fixed = report?.fixedTimeDistanceMeasurement
                    when {
                        report == null -> {
                            FixedTimeDistanceState.Calculating
                        }

                        fixed != null -> {
                            FixedTimeDistanceState.Measured(
                                fixed.fixedDurationMs,
                                fixed.distanceMeters,
                                run.goalSnapshot.goal?.distanceMeters,
                            )
                        }

                        else -> {
                            FixedTimeDistanceState.Incomplete
                        }
                    }
                } else {
                    null
                },
            holdDistance =
                if (start.journeyKind == JourneyKind.HOLD && start.axis == Axis.DISTANCE) {
                    HoldDistanceDetail(tracking.maxContinuousDistanceMeters)
                } else {
                    null
                },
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

/**
 * 기록 상세의 축 판단. 시작 조건의 journeyKind(001 계약 1.6.0)를 먼저 보고, 없으면(1.6.0 전 run·측정) 저장된 축을 쓴다.
 * 현재 여정이나 설정은 보지 않는다.
 */
internal object RecordJourneyAxis {
    /** 시간 고정: 늘리기·시간 고정 버티기, 1.6.0 전 `DURATION`. */
    fun isFixedDuration(start: RunStartSnapshot): Boolean =
        when (start.journeyKind) {
            JourneyKind.EXTEND -> true
            JourneyKind.HOLD -> start.axis == Axis.DURATION
            JourneyKind.REDUCE -> false
            null -> start.axis == Axis.DURATION
        }

    /** 목표 거리 실측 기록: 줄이기, 1.6.0 전 `RECORD`. */
    fun measuresTargetDistance(start: RunStartSnapshot): Boolean =
        when (start.journeyKind) {
            JourneyKind.REDUCE -> true
            JourneyKind.EXTEND, JourneyKind.HOLD -> false
            null -> start.axis == Axis.RECORD
        }
}
