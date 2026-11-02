package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState

/** 저장된 값만 읽는다. 사다리 준비·판정·예상 기록 계산은 각 소유 기능이 맡는다. */
class GrowthSeriesBuilder {
    /** 과거 측정의 결측을 현재 구성이나 이동 시간으로 보정하지 않는 조회 입력. */
    data class Measurement(
        val id: Id,
        val userId: Id,
        val runId: Id,
        val valid: Boolean,
        val axis: Axis,
        val goal: Goal?,
        val configuration: AssessmentConfiguration?,
        val sustainedMs: Long?,
        val distanceMeters: Double,
        val estimatedTargetTimeMs: Long?,
    ) {
        constructor(result: MeasurementResult) : this(
            result.id,
            result.userId,
            result.runId,
            result.valid,
            result.axis,
            result.goal,
            result.configuration,
            result.sustainedMs,
            result.distanceMeters,
            result.estimatedTargetTimeMs,
        )
    }

    fun build(
        runs: List<RunRecord>,
        measurements: List<MeasurementResult>,
        stage: StageState?,
        history: List<LadderReplacementHistory>,
        axis: Axis? = null,
        targetDistanceMeters: Double? = null,
    ): GrowthView = buildStored(runs, measurements.map(::Measurement), stage, history, axis, targetDistanceMeters)

    fun buildStored(
        runs: List<RunRecord>,
        measurements: List<Measurement>,
        stage: StageState?,
        history: List<LadderReplacementHistory>,
        axis: Axis? = null,
        targetDistanceMeters: Double? = null,
    ): GrowthView {
        val byRun = measurements.associateBy { it.runId }
        val eligible = runs.filter { it.endedAt != null }.distinctBy { it.id }.sortedWith(compareBy({ it.startedAt }, { it.id.toString() }))
        val points =
            eligible.flatMap { run ->
                val measurement = byRun[run.id]?.takeIf { it.userId == run.userId && it.valid }
                when (run.kind) {
                    RunKind.ASSESSMENT -> measurement?.let { assessment(run, it) }.orEmpty()
                    RunKind.CHALLENGE -> listOfNotNull(challenge(run))
                    else -> emptyList()
                }
            }
        val validMeasurements =
            eligible.filter { it.kind == RunKind.ASSESSMENT }.mapNotNull { run ->
                byRun[run.id]?.takeIf { it.valid && it.userId == run.userId && it.axis != Axis.WEIGHT }
            }
        val latest = validMeasurements.lastOrNull()
        val selectedAxis = axis ?: stage?.axis ?: latest?.axis
        val axes =
            (listOfNotNull(stage?.axis) + validMeasurements.map { it.axis } + points.map { it.seriesKey.axis })
                .distinct()
                .filter { it != Axis.WEIGHT }
        val distances =
            (
                points.filter { it.seriesKey.axis == Axis.RECORD }.mapNotNull { it.seriesKey.targetDistanceMeters } +
                    validMeasurements.filter { it.axis == Axis.RECORD }.mapNotNull { it.goal?.distanceMeters } +
                    listOfNotNull(stage?.takeIf { it.axis == Axis.RECORD }?.maintenanceGoal?.distanceMeters)
            ).distinct()
                .sorted()
        val selectedDistance =
            if (selectedAxis == Axis.RECORD) {
                targetDistanceMeters ?: stage?.takeIf { it.axis == Axis.RECORD }?.maintenanceGoal?.distanceMeters
                    ?: latest?.takeIf { it.axis == Axis.RECORD }?.goal?.distanceMeters ?: distances.lastOrNull()
            } else {
                null
            }
        val series =
            points
                .filter {
                    it.seriesKey.axis == selectedAxis &&
                        (selectedAxis != Axis.RECORD || it.seriesKey.targetDistanceMeters == selectedDistance)
                }.groupBy { it.seriesKey }
                .map { (key, values) ->
                    val valid = values.filter { it.measurementId != null && it.valueState == GrowthValueState.VALUE }
                    GrowthSeries(
                        key,
                        values.map { point ->
                            point.copy(
                                isFirstValid = point.measurementId != null && point == valid.firstOrNull(),
                                isLatestValid = point.measurementId != null && point == valid.lastOrNull(),
                            )
                        },
                        connectPoints = key.metric != GrowthMetric.RECORD_ESTIMATE,
                    )
                }
        return GrowthView(selectedAxis, selectedDistance, axes, distances, series, history.sortedBy { it.appliedAt })
    }

    private fun assessment(
        run: RunRecord,
        measurement: Measurement,
    ): List<GrowthPoint> =
        when (measurement.axis) {
            Axis.DURATION -> {
                val missing = measurement.configuration == null || measurement.sustainedMs == null
                listOf(
                    point(
                        run,
                        measurement,
                        GrowthMetric.ASSESSMENT_SUSTAINED,
                        if (missing) null else measurement.sustainedMs?.toDouble(),
                        if (missing) GrowthValueState.MISSING_MEASUREMENT_INFO else GrowthValueState.VALUE,
                    ),
                )
            }

            Axis.DISTANCE -> {
                listOf(point(run, measurement, GrowthMetric.DISTANCE, measurement.distanceMeters))
            }

            Axis.RECORD -> {
                buildList {
                    val target = measurement.goal?.distanceMeters ?: run.start.targetDistanceMeters
                    if (target != null && measurement.distanceMeters >= target) add(actual(run, measurement))
                    measurement.estimatedTargetTimeMs?.let { add(point(run, measurement, GrowthMetric.RECORD_ESTIMATE, it.toDouble())) }
                }
            }

            Axis.WEIGHT -> {
                emptyList()
            }
        }

    private fun challenge(run: RunRecord): GrowthPoint? =
        when (run.start.axis) {
            Axis.DURATION -> point(run, null, GrowthMetric.CHALLENGE_MOVING, run.tracking.movingMs.toDouble())
            Axis.DISTANCE -> point(run, null, GrowthMetric.DISTANCE, run.tracking.distanceMeters)
            Axis.RECORD -> actual(run, null)
            Axis.WEIGHT -> null
        }

    private fun actual(
        run: RunRecord,
        measurement: Measurement?,
    ): GrowthPoint {
        val target = measurement?.goal?.distanceMeters ?: run.start.targetDistanceMeters ?: run.goalSnapshot.goal?.distanceMeters
        val stored = run.report?.targetDistanceMeasurement?.takeIf { it.targetDistanceMeters == target }
        val state =
            when {
                stored != null -> GrowthValueState.VALUE
                run.report == null -> GrowthValueState.CALCULATING
                else -> GrowthValueState.INCOMPLETE
            }
        return point(run, measurement, GrowthMetric.RECORD_ACTUAL, stored?.movingMs?.toDouble(), state)
    }

    private fun point(
        run: RunRecord,
        measurement: Measurement?,
        metric: GrowthMetric,
        value: Double?,
        state: GrowthValueState = GrowthValueState.VALUE,
    ): GrowthPoint {
        val axis = measurement?.axis ?: run.start.axis
        val target =
            if (axis == Axis.RECORD) {
                measurement?.goal?.distanceMeters ?: run.start.targetDistanceMeters ?: run.goalSnapshot.goal?.distanceMeters
            } else {
                null
            }
        return GrowthPoint(
            SeriesKey(axis, metric, target, if (metric == GrowthMetric.ASSESSMENT_SUSTAINED) measurement?.configuration else null),
            run.id,
            measurement?.id,
            run.startedAt,
            value,
            state,
            run.judgement.status,
            false,
            false,
            run.start.ladderId,
            StageNumbers(run.start.currentStageNumber, run.start.selectedStageNumber, run.start.challengeStageNumber),
            run.goalSnapshot.goal,
            run.start.challengeGoal,
            run.judgement.promotionApplied,
            if (metric == GrowthMetric.RECORD_ESTIMATE) measurement?.distanceMeters else null,
            localDate = run.start.localDate,
            zoneId = run.start.zoneId,
            runKind = run.kind,
        )
    }
}
