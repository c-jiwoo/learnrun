package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.core.domain.stage.model.isJourneyRuleVersion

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
        val stageRuleVersion: String? = null,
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
            result.stageRuleVersion,
        )
    }

    fun build(
        runs: List<RunRecord>,
        measurements: List<MeasurementResult>,
        stage: StageState?,
        history: List<LadderReplacementHistory>,
        axis: Axis? = null,
        targetDistanceMeters: Double? = null,
        fixedDurationMs: Long? = null,
        journeys: List<Journey> = emptyList(),
    ): GrowthView =
        buildStored(runs, measurements.map(::Measurement), stage, history, axis, targetDistanceMeters, fixedDurationMs, journeys)

    /**
     * [axis]는 성장세 축이다. 거리 고정은 `RECORD`, 새 규칙 전 달리는 거리는 `DISTANCE`로 고른다.
     * 기본 축은 지금 여정(끝나지 않은 [journeys]), 없으면 적용된 [stage], 그것도 없으면 최근 유효 측정의 축이다.
     */
    fun buildStored(
        runs: List<RunRecord>,
        measurements: List<Measurement>,
        stage: StageState?,
        history: List<LadderReplacementHistory>,
        axis: Axis? = null,
        targetDistanceMeters: Double? = null,
        fixedDurationMs: Long? = null,
        journeys: List<Journey> = emptyList(),
    ): GrowthView {
        val byRun = measurements.associateBy { it.runId }
        val journeyById = journeys.associateBy { it.id }
        val eligible = runs.filter { it.endedAt != null }.distinctBy { it.id }.sortedWith(compareBy({ it.startedAt }, { it.id.toString() }))
        val points =
            eligible.flatMap { run ->
                val measurement = byRun[run.id]?.takeIf { it.userId == run.userId && it.valid }
                when (run.kind) {
                    RunKind.ASSESSMENT -> measurement?.let { assessment(run, it) }.orEmpty()
                    RunKind.CHALLENGE -> challenge(run, journeyById[run.start.journeyId])
                    else -> emptyList()
                }
            }
        val validMeasurements =
            eligible.filter { it.kind == RunKind.ASSESSMENT }.mapNotNull { run ->
                byRun[run.id]
                    ?.takeIf { it.valid && it.userId == run.userId && it.axis != Axis.WEIGHT }
                    ?.let { MeasuredAxis(it, measurementAxis(run, it)) }
            }
        val latest = validMeasurements.lastOrNull()
        val current = current(journeys, stage)
        val selectedAxis = axis ?: current?.axis ?: latest?.axis
        val axes =
            (listOfNotNull(current?.axis) + validMeasurements.map { it.axis } + points.map { it.seriesKey.axis })
                .distinct()
                .filter { it != Axis.WEIGHT }
        val currentDistance = current?.takeIf { it.axis == Axis.RECORD }?.targetDistanceMeters
        val distances =
            (
                points.filter { it.seriesKey.axis == Axis.RECORD }.mapNotNull { it.seriesKey.targetDistanceMeters } +
                    validMeasurements.filter { it.axis == Axis.RECORD }.mapNotNull { it.measurement.goal?.distanceMeters } +
                    listOfNotNull(currentDistance)
            ).distinct()
                .sorted()
        val selectedDistance =
            if (selectedAxis == Axis.RECORD) {
                targetDistanceMeters ?: currentDistance
                    ?: latest
                        ?.takeIf { it.axis == Axis.RECORD }
                        ?.measurement
                        ?.goal
                        ?.distanceMeters ?: distances.lastOrNull()
            } else {
                null
            }
        val fixedPoints = points.filter { it.metric == GrowthMetric.FIXED_TIME_DISTANCE }
        val currentFixed = current?.takeIf { it.axis == Axis.DURATION }?.fixedDurationMs
        val fixedDurations =
            (fixedPoints.mapNotNull { it.seriesKey.fixedDurationMs } + listOfNotNull(currentFixed))
                .distinct()
                .sorted()
        val selectedFixed =
            if (selectedAxis == Axis.DURATION) {
                fixedDurationMs ?: currentFixed ?: fixedPoints.lastOrNull()?.seriesKey?.fixedDurationMs
            } else {
                null
            }
        val series =
            points
                .map { withSelectedFixed(it, selectedFixed, selectedDistance) }
                .filter {
                    it.seriesKey.axis == selectedAxis &&
                        (selectedAxis != Axis.RECORD || it.seriesKey.targetDistanceMeters == selectedDistance) &&
                        (it.metric !in FIXED_DURATION_METRICS || it.seriesKey.fixedDurationMs == selectedFixed)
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
        return GrowthView(
            selectedAxis,
            selectedDistance,
            axes,
            distances,
            series,
            history.sortedBy { it.appliedAt },
            fixedDurationMs = selectedFixed,
            availableFixedDurationsMs = fixedDurations,
            journeyKinds = journeys.associate { it.id to it.kind },
            journeys = journeys.associate { it.id to GrowthJourney(it.id, it.kind, it.axis, it.fixedGoal, it.startedAt, it.endedAt) },
            startGoal =
                stage?.let { state ->
                    val holdPace = state.targetPace.takeIf { state.journeyKind == JourneyKind.HOLD }
                    GrowthStartGoal(state.firstStageNumber, state.firstStageGoal, holdPace)
                },
            journeyBests = journeyBests(points),
        )
    }

    /**
     * 여정 목록에서 그 여정을 못 찾은 버티기 점(동기화 지연, journeyId 없음)은 고정값이 비어 있다.
     * 값이 있는데 곡선에서 조용히 빠지지 않도록 지금 고른 고정값의 계열에 둔다.
     */
    private fun withSelectedFixed(
        point: GrowthPoint,
        selectedFixed: Long?,
        selectedDistance: Double?,
    ): GrowthPoint {
        val key = point.seriesKey
        return when {
            point.metric == GrowthMetric.CONTINUOUS_TIME && key.fixedDurationMs == null -> {
                point.copy(seriesKey = key.copy(fixedDurationMs = selectedFixed))
            }

            point.metric == GrowthMetric.CONTINUOUS_DISTANCE && key.targetDistanceMeters == null -> {
                point.copy(seriesKey = key.copy(targetDistanceMeters = selectedDistance))
            }

            else -> {
                point
            }
        }
    }

    /** 기록 도전의 저장값만으로 여정별 최고 기록을 고른다. 측정 점과 값이 없는 점은 쓰지 않는다. */
    private fun journeyBests(points: List<GrowthPoint>): Map<Id, GrowthJourneyBest> =
        points
            .filter {
                it.runKind == RunKind.CHALLENGE && it.journeyId != null && it.valueState == GrowthValueState.VALUE && it.value != null &&
                    it.metric in BEST_METRICS
            }.groupBy { checkNotNull(it.journeyId) }
            .mapValues { (_, values) ->
                val metric = values.first().metric
                val same = values.filter { it.metric == metric }.mapNotNull { it.value }
                GrowthJourneyBest(metric, if (metric.lowerIsBetter) same.min() else same.max())
            }

    /** 지금 여정의 성장세 축과 고정값. 프로필만 바뀌고 새 여정이 아직 없으면 지금 여정 그대로다(FR-012). */
    private fun current(
        journeys: List<Journey>,
        stage: StageState?,
    ): CurrentAxis? {
        val journey = journeys.lastOrNull { it.endedAt == null }
        if (journey != null) {
            return CurrentAxis(
                growthAxis(journey.axis, journey.kind, StageRuleConfig.RULE_VERSION),
                journey.fixedGoal.distanceMeters,
                journey.fixedGoal.durationMs.takeIf { journey.kind == JourneyKind.EXTEND || journey.kind == JourneyKind.HOLD },
            )
        }
        stage ?: return null
        // 여정이 없는 1.6.0 전 상태는 저장된 축을 그대로 쓴다.
        val axis =
            if (stage.journeyKind == null) {
                stage.axis
            } else {
                growthAxis(stage.axis, stage.journeyKind, StageRuleConfig.RULE_VERSION)
            }
        return CurrentAxis(
            axis,
            stage.maintenanceGoal.distanceMeters,
            stage.maintenanceGoal.durationMs.takeIf { stage.journeyKind == JourneyKind.EXTEND },
        )
    }

    private fun measurementAxis(
        run: RunRecord,
        measurement: Measurement,
    ): Axis = growthAxis(measurement.axis, null, measurement.stageRuleVersion ?: run.start.stageRuleVersion)

    private fun assessment(
        run: RunRecord,
        measurement: Measurement,
    ): List<GrowthPoint> =
        when (val axis = measurementAxis(run, measurement)) {
            Axis.DURATION -> {
                val missing = measurement.configuration == null || measurement.sustainedMs == null
                listOf(
                    point(
                        run,
                        measurement,
                        axis,
                        GrowthMetric.ASSESSMENT_SUSTAINED,
                        if (missing) null else measurement.sustainedMs?.toDouble(),
                        if (missing) GrowthValueState.MISSING_MEASUREMENT_INFO else GrowthValueState.VALUE,
                    ),
                )
            }

            Axis.DISTANCE -> {
                listOf(point(run, measurement, axis, GrowthMetric.DISTANCE, measurement.distanceMeters))
            }

            Axis.RECORD -> {
                buildList {
                    val target = measurement.goal?.distanceMeters ?: run.start.targetDistanceMeters
                    if (target != null && measurement.distanceMeters >= target) add(actual(run, measurement))
                    measurement.estimatedTargetTimeMs?.let {
                        add(point(run, measurement, axis, GrowthMetric.RECORD_ESTIMATE, it.toDouble()))
                    }
                }
            }

            Axis.WEIGHT -> {
                emptyList()
            }
        }

    private fun challenge(
        run: RunRecord,
        journey: Journey?,
    ): List<GrowthPoint> =
        when (val axis = growthAxis(run.start.axis, run.start.journeyKind, run.start.stageRuleVersion)) {
            Axis.DURATION -> {
                listOfNotNull(
                    point(run, null, axis, GrowthMetric.CHALLENGE_MOVING, run.tracking.movingMs.toDouble()),
                    if (run.start.journeyKind == JourneyKind.EXTEND) fixedTimeDistance(run) else null,
                    if (run.start.journeyKind == JourneyKind.HOLD) {
                        continuous(run, journey, axis, GrowthMetric.CONTINUOUS_TIME, run.tracking.maxContinuousMovingMs?.toDouble())
                    } else {
                        null
                    },
                )
            }

            Axis.DISTANCE -> {
                listOf(point(run, null, axis, GrowthMetric.DISTANCE, run.tracking.distanceMeters))
            }

            Axis.RECORD -> {
                // 거리 고정 버티기는 목표 거리 실측(009 FR-034)을 만들지 않으므로 완주 점 대신 이어 달린 거리를 쓴다.
                if (run.start.journeyKind == JourneyKind.HOLD) {
                    listOf(continuous(run, journey, axis, GrowthMetric.CONTINUOUS_DISTANCE, run.tracking.maxContinuousDistanceMeters))
                } else {
                    listOf(actual(run, null))
                }
            }

            Axis.WEIGHT -> {
                emptyList()
            }
        }

    /**
     * 009가 저장한 고정 시간 안 거리만 쓴다. 행이 없으면 report 유무로 계산 중·고정 시간 미달을 가르고,
     * 총 거리나 평균 페이스로 채우지 않는다.
     * 미달 거리(`partialDistanceMeters`)는 실제로 고정 시간 전에 멈춘 run(움직인 시간 < 고정 시간)에만 단다.
     * 고정 시간을 채웠는데 저장 행만 없는 run(예전 기록)은 총 거리가 고정 시간 안 거리가 아니어서 비워 둔다.
     */
    private fun fixedTimeDistance(run: RunRecord): GrowthPoint? {
        val stored = run.report?.fixedTimeDistanceMeasurement
        val fixedDurationMs =
            stored?.fixedDurationMs ?: run.goalSnapshot.goal?.durationMs ?: run.start.challengeGoal?.durationMs ?: return null
        val state =
            when {
                stored != null -> GrowthValueState.VALUE
                run.report == null -> GrowthValueState.CALCULATING
                else -> GrowthValueState.INCOMPLETE
            }
        return point(run, null, Axis.DURATION, GrowthMetric.FIXED_TIME_DISTANCE, stored?.distanceMeters, state, fixedDurationMs)
            .copy(
                partialDistanceMeters =
                    run.tracking.distanceMeters.takeIf {
                        state == GrowthValueState.INCOMPLETE && run.tracking.movingMs < fixedDurationMs
                    },
            )
    }

    /**
     * 버티기 여정 기록 도전의 점. 006이 저장한 쉬지 않고 이어 달린 값만 쓰고 총 거리·이동 시간으로 채우지 않는다.
     * 단계마다 바뀌는 목표 대신 여정의 고정값(30분·5km)으로 계열을 나눈다. 같은 고정값이면 여정이 바뀌어도 잇고(FR-013),
     * 고정값이 다른 여정의 점은 섞지 않는다. 여정을 모르면 고정값 없이 둔다.
     */
    private fun continuous(
        run: RunRecord,
        journey: Journey?,
        axis: Axis,
        metric: GrowthMetric,
        value: Double?,
    ): GrowthPoint {
        val point = point(run, null, axis, metric, value, if (value != null) GrowthValueState.VALUE else GrowthValueState.INCOMPLETE)
        val fixed = journey?.fixedGoal
        val key =
            if (metric == GrowthMetric.CONTINUOUS_TIME) {
                point.seriesKey.copy(targetDistanceMeters = null, fixedDurationMs = fixed?.durationMs)
            } else {
                point.seriesKey.copy(targetDistanceMeters = fixed?.distanceMeters)
            }
        return point.copy(seriesKey = key)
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
        return point(run, measurement, Axis.RECORD, GrowthMetric.RECORD_ACTUAL, stored?.movingMs?.toDouble(), state)
    }

    private fun point(
        run: RunRecord,
        measurement: Measurement?,
        axis: Axis,
        metric: GrowthMetric,
        value: Double?,
        state: GrowthValueState = GrowthValueState.VALUE,
        fixedDurationMs: Long? = null,
    ): GrowthPoint {
        val target =
            if (axis == Axis.RECORD) {
                measurement?.goal?.distanceMeters ?: run.start.targetDistanceMeters ?: run.goalSnapshot.goal?.distanceMeters
            } else {
                null
            }
        return GrowthPoint(
            SeriesKey(
                axis,
                metric,
                target,
                if (metric == GrowthMetric.ASSESSMENT_SUSTAINED) measurement?.configuration else null,
                fixedDurationMs,
            ),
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
            journeyId = run.start.journeyId,
            journeyKind = run.start.journeyKind,
            ruleVersion = measurement?.stageRuleVersion ?: run.start.stageRuleVersion,
        )
    }

    private data class MeasuredAxis(
        val measurement: Measurement,
        val axis: Axis,
    )

    private data class CurrentAxis(
        val axis: Axis,
        val targetDistanceMeters: Double?,
        val fixedDurationMs: Long?,
    )

    companion object {
        /** 고정 시간으로 계열을 나누는 지표. */
        private val FIXED_DURATION_METRICS = setOf(GrowthMetric.FIXED_TIME_DISTANCE, GrowthMetric.CONTINUOUS_TIME)

        /** 지난 목표 최고 기록으로 쓰는 기록 도전 지표. */
        private val BEST_METRICS =
            setOf(
                GrowthMetric.FIXED_TIME_DISTANCE,
                GrowthMetric.RECORD_ACTUAL,
                GrowthMetric.CONTINUOUS_TIME,
                GrowthMetric.CONTINUOUS_DISTANCE,
            )

        /**
         * 성장세 축. 시작 조건의 journeyKind를 먼저 보고, 없으면 저장된 축을 쓴다.
         * `DISTANCE` 기록이 거리 고정(`RECORD`)인지 이전 달리는 거리(`DISTANCE`)인지는 저장된 규칙 버전으로만 가른다.
         * 날짜나 journeyId 유무로 가르지 않고, 버전이 없으면 이전 규칙으로 본다(FR-013).
         */
        fun growthAxis(
            axis: Axis,
            journeyKind: JourneyKind?,
            ruleVersion: String?,
        ): Axis {
            val stored =
                when (journeyKind) {
                    JourneyKind.EXTEND -> Axis.DURATION
                    JourneyKind.REDUCE -> Axis.DISTANCE
                    JourneyKind.HOLD, null -> axis
                }
            return if (stored == Axis.DISTANCE && ruleVersion?.let(::isJourneyRuleVersion) == true) Axis.RECORD else stored
        }
    }
}
