package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.model.StageLadder
import kotlin.math.ceil
import kotlin.math.floor

/**
 * [JourneyRules]의 stage-2.0.0 구현(research §9·§10·§12·§13·§17). 수치는 [StageRuleConfig]에서만 읽는다.
 * 칸 나누기와 중간 목표 범위는 [LadderCalculator], 세계 기록 기준은 [WorldRecordLimit]이 계산한다.
 */
class DefaultJourneyRules(
    private val config: StageRuleConfig = StageRuleConfig.DEFAULT,
    private val calculator: LadderCalculator = LadderCalculator(config),
) : JourneyRules {
    private val limit = WorldRecordLimit(config)

    // FR-007 반올림 단위. 거리 10m, 시간 1초.
    private val distanceUnit = config.distanceRoundingMeters
    private val timeUnit = config.timeRoundingMs.toDouble()

    override val ruleVersion: String = config.ruleVersion

    override fun vdot(
        distanceMeters: Double,
        durationMs: Long,
    ): Double = Vdot.of(distanceMeters, durationMs.toDouble())

    override fun firstJourney(
        measurement: MeasurementResult,
        target: ProfileStageTarget,
        longestContinuous: ContinuousSegment?,
    ): JourneyPreview {
        if (!measurement.valid) invalid(ValidationCodes.NOT_ALLOWED, "measurement.valid")
        val fixed = fixedOf(target)
        // 처음 달려요는 걷기 구간이 섞이므로 실제로 가장 길게 이어 달린 구간으로만 버티기 1단계를 정한다(research §12).
        if (measurement.configuration == AssessmentConfiguration.WALK_RUN) {
            val segment = longestContinuous ?: invalid(ValidationCodes.REQUIRED, "longestContinuous")
            return holdJourney(effortOf(segment, "longestContinuous"), fixed, HoldReason.WALK_RUN)
        }
        return measuredJourney(Effort.of(measurement.distanceMeters, measurement.sustainedMs, "measurement"), fixed)
    }

    override fun nextJourney(
        previous: StageLadder,
        clearedRun: RunRecord,
        target: ProfileStageTarget,
    ): JourneyPreview {
        if (!previous.isJourney) invalid(ValidationCodes.NOT_ALLOWED, "previous.ruleVersion")
        if (clearedRun.start.ladderId != previous.id) invalid(ValidationCodes.MISMATCH, "clearedRun.start.ladderId")
        val effort =
            when (previous.kind ?: invalid(ValidationCodes.REQUIRED, "previous.kind")) {
                JourneyKind.EXTEND -> {
                    val measured =
                        clearedRun.report?.fixedTimeDistanceMeasurement
                            ?: invalid(ValidationCodes.REQUIRED, "clearedRun.report.fixedTimeDistanceMeasurement")
                    Effort.of(measured.distanceMeters, measured.fixedDurationMs, "clearedRun.report.fixedTimeDistanceMeasurement")
                }

                JourneyKind.REDUCE -> {
                    val measured =
                        clearedRun.report?.targetDistanceMeasurement
                            ?: invalid(ValidationCodes.REQUIRED, "clearedRun.report.targetDistanceMeasurement")
                    Effort.of(measured.targetDistanceMeters, measured.movingMs, "clearedRun.report.targetDistanceMeasurement")
                }

                // 버티기를 끝냈으면 고정값을 쉬지 않고 달린 기록으로 프로필 고정값의 늘리기·줄이기를 만든다(FR-036·039).
                JourneyKind.HOLD -> {
                    continuousEffort(clearedRun)
                }
            }
        return convertedJourney(effort, fixedOf(target))
    }

    override fun goalChangeJourney(
        basis: JourneyBasis,
        hasDoneFixedValue: Boolean,
        target: ProfileStageTarget,
    ): JourneyPreview {
        val fixed = fixedOf(target)
        val (effort, walkRun) =
            when (basis) {
                is JourneyBasis.Run -> {
                    continuousEffort(basis.run) to false
                }

                is JourneyBasis.Measurement -> {
                    val measurement = basis.measurement
                    if (!measurement.valid) invalid(ValidationCodes.NOT_ALLOWED, "basis.measurement.valid")
                    if (measurement.configuration == AssessmentConfiguration.WALK_RUN) {
                        val segment = basis.longestContinuous ?: invalid(ValidationCodes.REQUIRED, "basis.longestContinuous")
                        effortOf(segment, "basis.longestContinuous") to true
                    } else {
                        Effort.of(measurement.distanceMeters, measurement.sustainedMs, "basis.measurement") to false
                    }
                }
            }
        return when {
            hasDoneFixedValue -> convertedJourney(effort, fixed)
            walkRun -> holdJourney(effort, fixed, HoldReason.WALK_RUN)
            else -> measuredJourney(effort, fixed)
        }
    }

    override fun fromFirstStage(
        kind: JourneyKind,
        firstStageGoal: Goal,
        firstPaceRange: PaceRange,
        target: ProfileStageTarget,
    ): JourneyPreview {
        val fixed = fixedOf(target)
        if (!kind.accepts(fixed.axis)) invalid(ValidationCodes.MISMATCH, "kind")
        if (firstPaceRange.validate() !is DomainResult.Success) invalid(ValidationCodes.OUT_OF_RANGE, "firstPaceRange")
        val first = firstStageGoal
        val matchesFixed =
            first.axis == fixed.axis &&
                first.targetWeightKg == null &&
                first.periodWeeks == null &&
                when (kind) {
                    JourneyKind.EXTEND -> {
                        first.durationMs == fixed.durationMs && first.distanceMeters != null && first.targetTimeMs == null
                    }

                    JourneyKind.REDUCE -> {
                        first.distanceMeters == fixed.distanceMeters && first.targetTimeMs != null &&
                            first.durationMs == null
                    }

                    JourneyKind.HOLD -> {
                        isHoldFirstInRange(first, fixed)
                    }
                }
        if (!matchesFixed) invalid(ValidationCodes.MISMATCH, "firstStageGoal")
        if (kind != JourneyKind.HOLD && (first.validate() !is DomainResult.Success || clampToLimits(first) != first)) {
            invalid(ValidationCodes.OUT_OF_RANGE, "firstStageGoal")
        }
        return when (kind) {
            JourneyKind.HOLD -> {
                preview(kind, fixed, first, firstPaceRange, fixed.goal, holdReason = null, recommended = null)
            }

            JourneyKind.EXTEND -> {
                scoredJourney(first, fixed, Vdot.of(first.distanceMeters!!, first.durationMs!!.toDouble()), firstPaceRange)
            }

            JourneyKind.REDUCE -> {
                scoredJourney(first, fixed, Vdot.of(first.distanceMeters!!, first.targetTimeMs!!.toDouble()), firstPaceRange)
            }
        }
    }

    override fun selectJourneyGoal(
        preview: JourneyPreview,
        journeyGoal: Goal?,
    ): JourneyPreview {
        if (!preview.intermediateGoal) {
            if (journeyGoal != null && journeyGoal != preview.journeyGoal) invalid(ValidationCodes.MISMATCH, "journeyGoal")
            return preview
        }
        val goal = journeyGoal ?: invalid(ValidationCodes.REQUIRED, "journeyGoal")
        val reachable = requireNotNull(preview.reachableGoal)
        val first = preview.firstStageGoal
        val sameShape =
            goal.axis == preview.axis &&
                goal.targetWeightKg == null &&
                goal.periodWeeks == null &&
                when (preview.kind) {
                    JourneyKind.EXTEND -> {
                        goal.durationMs == preview.fixedDurationMs && goal.distanceMeters != null &&
                            goal.targetTimeMs == null
                    }

                    JourneyKind.REDUCE -> {
                        goal.distanceMeters == preview.targetDistanceMeters && goal.targetTimeMs != null &&
                            goal.durationMs == null
                    }

                    JourneyKind.HOLD -> {
                        goal.targetTimeMs == null &&
                            (
                                if (preview.axis ==
                                    Axis.DURATION
                                ) {
                                    goal.durationMs != null && goal.distanceMeters == null
                                } else {
                                    goal.distanceMeters != null &&
                                        goal.durationMs == null
                                }
                            )
                    }
                }
        if (!sameShape) invalid(ValidationCodes.MISMATCH, "journeyGoal")
        val inRange =
            if (preview.kind == JourneyKind.HOLD) {
                holdValue(goal) > holdValue(first) && holdValue(goal) <= holdValue(reachable)
            } else {
                isHarder(preview.kind, goal, first) && !isHarder(preview.kind, goal, reachable)
            }
        if (!inRange) invalid(ValidationCodes.OUT_OF_RANGE, "journeyGoal")
        val plan =
            calculator.create(
                JourneyLadderInput(
                    kind = preview.kind,
                    axis = preview.axis,
                    fixedDurationMs = preview.fixedDurationMs,
                    targetDistanceMeters = preview.targetDistanceMeters,
                    firstStageGoal = first,
                    journeyGoal = goal,
                    firstPaceRange = preview.firstPaceRange,
                ),
            )
        return preview.copy(
            journeyGoal = plan.journeyGoal,
            maxStageNumber = plan.maxStageNumber,
            firstGap = plan.firstGap,
        )
    }

    override fun recommendedFinalTarget(
        vdot: Double,
        target: ProfileStageTarget,
    ): Goal {
        require(vdot.isFinite() && vdot > 0.0) { "vdot must be a positive finite number" }
        return scoredGoal(fixedOf(target), vdot, ratio = 1.0)
    }

    override fun clampToLimits(goal: Goal): Goal? {
        return when (goal.axis) {
            Axis.DURATION -> {
                val duration = (goal.durationMs ?: return null).coerceIn(config.minDurationMs, config.maxDurationMs)
                val distance = goal.distanceMeters?.let { minOf(it, extendLimit(duration)) }
                Goal(Axis.DURATION, durationMs = duration, distanceMeters = distance)
            }

            Axis.DISTANCE, Axis.RECORD -> {
                val raw = goal.distanceMeters?.takeIf { it.isFinite() } ?: return null
                val distance = raw.coerceIn(config.minDistanceMeters, config.maxDistanceMeters)
                val record = goal.targetTimeMs?.let { maxOf(it, reduceLimit(distance)) }
                Goal(goal.axis, distanceMeters = distance, targetTimeMs = record)
            }

            Axis.WEIGHT -> {
                null
            }
        }
    }

    /** 측정 근거 1단계(FR-008). 예상 기록에 0.9를 적용하고 1단계 페이스가 걷기 기준보다 느리면 버티기로 바꾼다(FR-036). */
    private fun measuredJourney(
        effort: Effort,
        fixed: FixedValue,
    ): JourneyPreview {
        val vdot = effort.vdot
        val pace =
            when (fixed.axis) {
                Axis.DURATION -> {
                    val distance = floorTo(Vdot.distanceMeters(vdot, fixed.durationMs!!.toDouble()) * config.firstStageRatio, distanceUnit)
                    if (distance <= 0.0) Double.POSITIVE_INFINITY else fixed.durationMs / distance
                }

                else -> {
                    ceilTo(Vdot.durationMs(vdot, fixed.distanceMeters!!) / config.firstStageRatio, timeUnit) / fixed.distanceMeters
                }
            }
        if (pace > config.walkingPaceThresholdSecPerKm + config.tolerance) return holdJourney(effort, fixed, HoldReason.WALKING_PACE)
        val first = clampToLimits(scoredGoal(fixed, vdot, config.firstStageRatio))!!
        return scoredJourney(first, fixed, recommendedFrom = vdot)
    }

    /** 이미 달린 값으로 1단계를 정한다(FR-008 다음 여정, FR-042 해 본 고정값). 0.9를 쓰지 않고 같은 고정값이면 실제 값을 그대로 쓴다. */
    private fun convertedJourney(
        effort: Effort,
        fixed: FixedValue,
    ): JourneyPreview {
        val raw =
            when (fixed.axis) {
                Axis.DURATION -> {
                    val duration = fixed.durationMs!!
                    val distance =
                        if (effort.durationMs == duration) effort.distanceMeters else Vdot.distanceMeters(effort.vdot, duration.toDouble())
                    Goal(Axis.DURATION, durationMs = duration, distanceMeters = floorTo(distance, distanceUnit))
                }

                else -> {
                    val distance = fixed.distanceMeters!!
                    val record =
                        if (effort.distanceMeters == distance) {
                            effort.durationMs.toDouble()
                        } else {
                            Vdot.durationMs(effort.vdot, distance)
                        }
                    Goal(Axis.DISTANCE, distanceMeters = distance, targetTimeMs = ceilTo(record, timeUnit).toLong())
                }
            }
        if (raw.axis == Axis.DURATION && raw.distanceMeters!! <= 0.0) invalid(ValidationCodes.OUT_OF_RANGE, "basis.distanceMeters")
        return scoredJourney(clampToLimits(raw)!!, fixed, recommendedFrom = effort.vdot)
    }

    private fun scoredJourney(
        first: Goal,
        fixed: FixedValue,
        recommendedFrom: Double,
        pace: PaceRange? = null,
    ): JourneyPreview {
        val kind = if (fixed.axis == Axis.DURATION) JourneyKind.EXTEND else JourneyKind.REDUCE
        val final = fixed.finalTarget
        // 최종 목표가 1단계보다 쉽거나 같으면 1단계 하나로 끝나는 여정이다. 깨면 다음 목표 정하기로 넘어간다.
        val journeyTarget = final?.let { if (isHarder(kind, it, first)) it else first }
        val recommended = if (final == null) recommendedFinalTarget(recommendedFrom, fixed) else null
        return preview(kind, fixed, first, pace ?: paceAround(paceOf(kind, first)), journeyTarget, holdReason = null, recommended)
    }

    /** 버티기 1단계는 쉬지 않고 달린 시간·거리 × 0.9이고 여정 목표는 고정값이다(FR-036, research §12). */
    private fun holdJourney(
        effort: Effort,
        fixed: FixedValue,
        reason: HoldReason,
    ): JourneyPreview {
        val first =
            if (fixed.axis == Axis.DURATION) {
                val duration = floorTo(effort.durationMs * config.firstStageRatio, timeUnit).toLong()
                Goal(Axis.DURATION, durationMs = duration.coerceIn(config.minDurationMs, fixed.durationMs!!))
            } else {
                val distance = floorTo(effort.distanceMeters * config.firstStageRatio, distanceUnit)
                Goal(Axis.DISTANCE, distanceMeters = distance.coerceIn(config.minDistanceMeters, fixed.distanceMeters!!))
            }
        // 버티기 페이스 범위의 중심은 측정에서 쉬지 않고 달린 구간의 평균 페이스다(FR-007).
        val pace = paceAround(effort.durationMs / effort.distanceMeters)
        return preview(JourneyKind.HOLD, fixed, first, pace, fixed.goal, reason, recommended = null)
    }

    /** 여정을 푼다. 30단계로 여정 목표에 못 닿으면 중간 목표 후보를 만들고 가장 어려운 후보로 푼 값을 보여 준다(FR-010). */
    private fun preview(
        kind: JourneyKind,
        fixed: FixedValue,
        first: Goal,
        pace: PaceRange,
        journeyTarget: Goal?,
        holdReason: HoldReason?,
        recommended: Goal?,
    ): JourneyPreview {
        val input =
            JourneyLadderInput(
                kind = kind,
                axis = fixed.axis,
                fixedDurationMs = fixed.durationMs,
                targetDistanceMeters = fixed.distanceMeters,
                firstStageGoal = first,
                journeyGoal = journeyTarget,
                firstPaceRange = pace,
            )
        var reachable: Goal? = null
        var options = emptyList<Goal>()
        val plan =
            try {
                calculator.create(input)
            } catch (_: JourneyGoalUnreachableException) {
                reachable = calculator.reachableGoal(input)
                options = intermediateOptions(input, reachable)
                calculator.create(input.copy(journeyGoal = options.last()))
            }
        return JourneyPreview(
            kind = kind,
            axis = fixed.axis,
            fixedDurationMs = fixed.durationMs,
            targetDistanceMeters = fixed.distanceMeters,
            finalTarget = fixed.finalTarget,
            firstStageGoal = first,
            firstPaceRange = pace,
            journeyGoal = plan.journeyGoal,
            maxStageNumber = plan.maxStageNumber,
            startVdot = plan.startVdot,
            firstGap = plan.firstGap,
            holdReason = holdReason,
            reachableGoal = reachable,
            intermediateOptions = options,
            defaultIntermediate = options.lastOrNull(),
            recommendedFinalTarget = recommended,
            ruleVersion = plan.ruleVersion,
        )
    }

    /**
     * FR-010·research §10 중간 목표 후보. 버티기는 1단계보다 크고 닿을 수 있는 범위 안인 이정표, 늘리기·줄이기는 닿을 수 있는
     * 최대값과 그보다 한두 칸 작은 값(최대값으로 만든 여정의 마지막 세 단계)이다. 쉬운 값에서 어려운 값 순서다.
     */
    private fun intermediateOptions(
        input: JourneyLadderInput,
        reachable: Goal,
    ): List<Goal> {
        val first = input.firstStageGoal
        if (input.kind == JourneyKind.HOLD) {
            val milestones =
                if (input.axis == Axis.DURATION) {
                    config.intermediateDurationMilestonesMs.map { Goal(Axis.DURATION, durationMs = it) }
                } else {
                    config.intermediateDistanceMilestonesMeters.map { Goal(Axis.DISTANCE, distanceMeters = it) }
                }
            val start = holdValue(first)
            val end = holdValue(reachable)
            return milestones
                .filter { holdValue(it) > start && holdValue(it) <= end }
                .ifEmpty { listOf(reachable) }
        }
        val open = calculator.create(input.copy(journeyGoal = null))
        val last = open.maxStageNumber
        return (maxOf(2, last - 2)..last)
            .map { requireNotNull(calculator.stepAt(open, it)).maintenanceGoal }
            .distinct()
            .filter { isHarder(input.kind, it, first) }
            .ifEmpty { listOf(reachable) }
    }

    /** 프로필 목표에서 여정 축·고정값·최종 목표를 읽는다. 이전 RECORD 목표는 거리 고정 + 목표 기록으로 본다. */
    private fun fixedOf(target: ProfileStageTarget): FixedValue {
        val goal = target.goal
        return when (target.axis) {
            Axis.DURATION -> {
                val duration = goal?.durationMs ?: config.defaultFixedDurationMs
                if (duration !in config.minDurationMs..config.maxDurationMs) invalid(ValidationCodes.OUT_OF_RANGE, "target.goal.durationMs")
                val final = goal?.distanceMeters?.let { clampToLimits(Goal(Axis.DURATION, durationMs = duration, distanceMeters = it)) }
                FixedValue(Axis.DURATION, durationMs = duration, distanceMeters = null, finalTarget = final)
            }

            Axis.DISTANCE, Axis.RECORD -> {
                val distance =
                    (if (target.axis == Axis.RECORD) target.targetDistanceMeters ?: goal?.distanceMeters else goal?.distanceMeters)
                        ?: target.targetDistanceMeters
                        ?: invalid(ValidationCodes.REQUIRED, "target.goal.distanceMeters")
                if (!distance.isFinite() || distance !in config.minDistanceMeters..config.maxDistanceMeters) {
                    invalid(ValidationCodes.OUT_OF_RANGE, "target.goal.distanceMeters")
                }
                val final =
                    goal?.targetTimeMs?.let { clampToLimits(Goal(Axis.DISTANCE, distanceMeters = distance, targetTimeMs = it)) }
                FixedValue(Axis.DISTANCE, durationMs = null, distanceMeters = distance, finalTarget = final)
            }

            Axis.WEIGHT -> {
                invalid(ValidationCodes.NOT_ALLOWED, "target.axis")
            }
        }
    }

    private fun recommendedFinalTarget(
        vdot: Double,
        fixed: FixedValue,
    ): Goal = scoredGoal(fixed, vdot, ratio = 1.0)

    /** [vdot]의 고정값 예상 기록에 [ratio]를 적용한다. 시간 고정은 거리 × ratio를 10m 내림, 거리 고정은 기록 ÷ ratio를 1초 올림한다. */
    private fun scoredGoal(
        fixed: FixedValue,
        vdot: Double,
        ratio: Double,
    ): Goal {
        val raw =
            if (fixed.axis == Axis.DURATION) {
                val duration = fixed.durationMs!!
                val distance = floorTo(Vdot.distanceMeters(vdot, duration.toDouble()) * ratio, distanceUnit)
                Goal(Axis.DURATION, durationMs = duration, distanceMeters = distance)
            } else {
                val distance = fixed.distanceMeters!!
                val record = ceilTo(Vdot.durationMs(vdot, distance) / ratio, timeUnit).toLong()
                Goal(Axis.DISTANCE, distanceMeters = distance, targetTimeMs = record)
            }
        return clampToLimits(raw)!!
    }

    /** 고정 시간 안 목표 거리의 가장 먼 값. 세계 기록 기준 거리보다 짧은 10m 단위이고 42.195km를 넘지 않는다. */
    private fun extendLimit(durationMs: Long): Double {
        val bound = limit.maxDistanceMeters(durationMs)
        var distance = floorTo(bound, distanceUnit)
        if (bound - distance <= config.tolerance) distance -= distanceUnit
        return minOf(distance, config.maxDistanceMeters)
    }

    /** 고정 거리 목표 기록의 가장 빠른 값. 세계 기록 기준보다 느린 1초 단위다. */
    private fun reduceLimit(distanceMeters: Double): Long {
        val bound = limit.minRecordMs(distanceMeters)
        var record = ceilTo(bound, timeUnit)
        if (record - bound <= config.tolerance) record += timeUnit
        return maxOf(record.toLong(), config.minRecordMs)
    }

    /**
     * run의 최대 연속 이동 구간(research §9). 구간 거리·시간 중 저장하지 않은 쪽은 run 평균 페이스로 나눠 구한다.
     * 시간 고정은 최대 연속 이동 시간, 거리 버티기는 최대 연속 이동 거리를 기준으로 한다.
     */
    private fun continuousEffort(run: RunRecord): Effort {
        val tracking = run.tracking
        val movingMs = tracking.movingMs
        val distance = tracking.distanceMeters
        if (movingMs <= 0L || !(distance > 0.0)) invalid(ValidationCodes.OUT_OF_RANGE, "basis.tracking")
        val continuousDistance = tracking.maxContinuousDistanceMeters
        return if (continuousDistance != null) {
            Effort.of(continuousDistance, Math.round(movingMs * continuousDistance / distance), "basis.tracking")
        } else {
            val continuousMs = tracking.maxContinuousMovingMs ?: movingMs
            val continuous = if (continuousMs == movingMs) distance else distance * continuousMs / movingMs
            Effort.of(continuous, continuousMs, "basis.tracking")
        }
    }

    private fun effortOf(
        segment: ContinuousSegment,
        field: String,
    ): Effort = Effort.of(segment.distanceMeters, segment.durationMs, field)

    private fun paceOf(
        kind: JourneyKind,
        goal: Goal,
    ): Double =
        if (kind == JourneyKind.EXTEND) {
            goal.durationMs!!.toDouble() / goal.distanceMeters!!
        } else {
            goal.targetTimeMs!!.toDouble() / goal.distanceMeters!!
        }

    /** 중심 ± 15초/km. fast가 0 이하가 되면 1초/km로 자른다(research §10). */
    private fun paceAround(center: Double): PaceRange {
        val fast = maxOf(config.recordPaceFloorSecPerKm, center - config.paceHalfWidthSecPerKm)
        return PaceRange(fastSecPerKm = fast, slowSecPerKm = maxOf(fast, center + config.paceHalfWidthSecPerKm))
    }

    private fun isHarder(
        kind: JourneyKind,
        goal: Goal,
        other: Goal,
    ): Boolean =
        if (kind == JourneyKind.EXTEND) {
            goal.distanceMeters!! > other.distanceMeters!!
        } else {
            goal.targetTimeMs!! < other.targetTimeMs!!
        }

    /** 버티기 1단계는 축 값 하나만 갖고 FR-010 하한 이상, 고정값 이하다. */
    private fun isHoldFirstInRange(
        first: Goal,
        fixed: FixedValue,
    ): Boolean =
        first.targetTimeMs == null &&
            if (fixed.axis == Axis.DURATION) {
                val duration = first.durationMs
                first.distanceMeters == null && duration != null && duration in config.minDurationMs..fixed.durationMs!!
            } else {
                val distance = first.distanceMeters
                first.durationMs == null && distance != null && distance.isFinite() &&
                    distance in config.minDistanceMeters..fixed.distanceMeters!!
            }

    private fun holdValue(goal: Goal): Double = goal.durationMs?.toDouble() ?: goal.distanceMeters!!

    private fun floorTo(
        value: Double,
        unit: Double,
    ): Double = floor(value / unit + config.tolerance) * unit

    private fun ceilTo(
        value: Double,
        unit: Double,
    ): Double = ceil(value / unit - config.tolerance) * unit

    /** 여정 축의 고정값과 FR-010 범위로 자른 최종 목표. */
    private data class FixedValue(
        val axis: Axis,
        val durationMs: Long?,
        val distanceMeters: Double?,
        val finalTarget: Goal?,
    ) {
        val goal: Goal
            get() =
                if (axis == Axis.DURATION) {
                    Goal(Axis.DURATION, durationMs = durationMs)
                } else {
                    Goal(Axis.DISTANCE, distanceMeters = distanceMeters)
                }
    }

    /** 쉬지 않고 달린 거리·시간 한 쌍. VDOT와 버티기 1단계의 근거다. */
    private class Effort private constructor(
        val distanceMeters: Double,
        val durationMs: Long,
    ) {
        val vdot: Double get() = Vdot.of(distanceMeters, durationMs.toDouble())

        companion object {
            fun of(
                distanceMeters: Double,
                durationMs: Long,
                field: String,
            ): Effort {
                if (!distanceMeters.isFinite() || distanceMeters <= 0.0) invalid(ValidationCodes.OUT_OF_RANGE, "$field.distanceMeters")
                if (durationMs <= 0L) invalid(ValidationCodes.OUT_OF_RANGE, "$field.durationMs")
                return Effort(distanceMeters, durationMs)
            }
        }
    }
}

private fun invalid(
    code: String,
    field: String,
): Nothing = throw JourneyValidationException(code, field)
