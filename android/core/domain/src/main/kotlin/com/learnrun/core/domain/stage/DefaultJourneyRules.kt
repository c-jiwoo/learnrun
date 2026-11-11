package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.model.StageLadder
import kotlin.math.abs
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

    // 2026-11-09: 처음 달려요(이전 WALK_RUN 측정 포함)도 다른 측정과 같이 쉬지 않고 달린 값으로 판단한다(003 FR-013).
    override fun firstJourney(
        measurement: MeasurementResult,
        target: ProfileStageTarget,
    ): JourneyPreview {
        if (!measurement.valid) invalid(ValidationCodes.NOT_ALLOWED, "measurement.valid")
        val fixed = fixedOf(target)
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
        val effort =
            when (basis) {
                is JourneyBasis.Run -> {
                    continuousEffort(basis.run)
                }

                is JourneyBasis.Measurement -> {
                    val measurement = basis.measurement
                    if (!measurement.valid) invalid(ValidationCodes.NOT_ALLOWED, "basis.measurement.valid")
                    Effort.of(measurement.distanceMeters, measurement.sustainedMs, "basis.measurement")
                }
            }
        return if (hasDoneFixedValue) convertedJourney(effort, fixed) else measuredJourney(effort, fixed)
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
                holdPreview(fixed, first, firstPaceRange, holdReason = null)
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
        if (!preview.showsGoalPicker) {
            if (journeyGoal != null && journeyGoal != preview.journeyGoal) invalid(ValidationCodes.MISMATCH, "journeyGoal")
            return preview
        }
        val goal = journeyGoal ?: preview.defaultIntermediate ?: invalid(ValidationCodes.REQUIRED, "journeyGoal")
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
        // 후보는 그대로 받고, 직접 입력은 범위 안이고 입력 단위에 맞아야 한다. 단위에 맞지 않는 값도 받을 수 있는 값 밖이라 OUT_OF_RANGE다.
        val range = preview.goalInputRange
        val accepted =
            goal in preview.intermediateOptions ||
                (
                    range != null &&
                        isAligned(preview.kind, goal) &&
                        difficulty(preview.kind, goal) >= difficulty(preview.kind, range.easiest) - config.tolerance &&
                        difficulty(preview.kind, goal) <= difficulty(preview.kind, range.hardest) + config.tolerance
                )
        if (!accepted) invalid(ValidationCodes.OUT_OF_RANGE, "journeyGoal")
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
            // 늘리기·줄이기는 고른 여정 목표가 곧 최종 목표다(목표 하나로 합치기, 2026-11-09). 버티기 고정값은 그대로 둔다.
            finalTarget = if (preview.kind == JourneyKind.HOLD) preview.finalTarget else plan.journeyGoal,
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
        val recommended = if (fixed.finalTarget == null) recommendedFinalTarget(recommendedFrom, fixed) else null
        return scoredPreview(kind, fixed, first, pace ?: paceAround(paceOf(kind, first)), recommended)
    }

    /**
     * 늘리기·줄이기 여정을 푼다(FR-010, 2026-11-09). 30단계로 닿는지와 관계없이 후보 하나와 직접 입력 범위를 늘 둔다.
     * 후보는 최종 목표가 1단계보다 어렵고 30단계로 닿으면 그 값, 아니면(못 닿거나 비었거나 1단계보다 어렵지 않으면)
     * 닿을 수 있는 가장 어려운 값을 쉬운 쪽으로 입력 단위에 맞춘 값이다. 맞춘 값이 1단계보다 어렵지 않으면 맞추지 않은 값을 쓴다.
     */
    private fun scoredPreview(
        kind: JourneyKind,
        fixed: FixedValue,
        first: Goal,
        pace: PaceRange,
        recommended: Goal?,
    ): JourneyPreview {
        val input =
            JourneyLadderInput(
                kind = kind,
                axis = fixed.axis,
                fixedDurationMs = fixed.durationMs,
                targetDistanceMeters = fixed.distanceMeters,
                firstStageGoal = first,
                journeyGoal = null,
                firstPaceRange = pace,
            )
        val raw = calculator.reachableGoal(input)
        val reachable = alignEasier(kind, raw).takeIf { isHarder(kind, it, first) } ?: raw
        val finalPlan =
            fixed.finalTarget?.takeIf { isHarder(kind, it, first) }?.let {
                try {
                    calculator.create(input.copy(journeyGoal = it))
                } catch (_: JourneyGoalUnreachableException) {
                    null
                }
            }
        val plan = finalPlan ?: calculator.create(input.copy(journeyGoal = reachable))
        return journeyPreview(
            kind = kind,
            fixed = fixed,
            first = first,
            pace = pace,
            plan = plan,
            holdReason = null,
            reachable = reachable,
            options = listOf(plan.journeyGoal),
            range = inputRange(kind, first, reachable),
            recommended = recommended,
        )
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
        return holdPreview(fixed, first, pace, reason)
    }

    /** 버티기 여정을 푼다. 30단계로 고정값에 못 닿으면 이정표 후보·직접 입력 범위를 만들고 가장 큰 후보로 푼 값을 보여 준다(FR-010). */
    private fun holdPreview(
        fixed: FixedValue,
        first: Goal,
        pace: PaceRange,
        holdReason: HoldReason?,
    ): JourneyPreview {
        val input =
            JourneyLadderInput(
                kind = JourneyKind.HOLD,
                axis = fixed.axis,
                fixedDurationMs = fixed.durationMs,
                targetDistanceMeters = fixed.distanceMeters,
                firstStageGoal = first,
                journeyGoal = fixed.goal,
                firstPaceRange = pace,
            )
        var reachable: Goal? = null
        var options = emptyList<Goal>()
        val plan =
            try {
                calculator.create(input)
            } catch (_: JourneyGoalUnreachableException) {
                reachable = calculator.reachableGoal(input)
                options = holdMilestones(input, reachable)
                calculator.create(input.copy(journeyGoal = options.last()))
            }
        return journeyPreview(
            kind = JourneyKind.HOLD,
            fixed = fixed,
            first = first,
            pace = pace,
            plan = plan,
            holdReason = holdReason,
            reachable = reachable,
            options = options,
            range = reachable?.let { inputRange(JourneyKind.HOLD, first, it) },
            recommended = null,
        )
    }

    private fun journeyPreview(
        kind: JourneyKind,
        fixed: FixedValue,
        first: Goal,
        pace: PaceRange,
        plan: JourneyLadderPlan,
        holdReason: HoldReason?,
        reachable: Goal?,
        options: List<Goal>,
        range: JourneyGoalRange?,
        recommended: Goal?,
    ): JourneyPreview =
        JourneyPreview(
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
            goalInputRange = range,
        )

    /** FR-010·research §10 버티기 중간 목표 후보. 1단계보다 크고 닿을 수 있는 범위 안인 이정표이고 쉬운 값에서 어려운 값 순서다. */
    private fun holdMilestones(
        input: JourneyLadderInput,
        reachable: Goal,
    ): List<Goal> {
        val milestones =
            if (input.axis == Axis.DURATION) {
                config.intermediateDurationMilestonesMs.map { Goal(Axis.DURATION, durationMs = it) }
            } else {
                config.intermediateDistanceMilestonesMeters.map { Goal(Axis.DISTANCE, distanceMeters = it) }
            }
        val start = holdValue(input.firstStageGoal)
        val end = holdValue(reachable)
        return milestones
            .filter { holdValue(it) > start && holdValue(it) <= end }
            .ifEmpty { listOf(reachable) }
    }

    /**
     * 직접 입력 범위(FR-010, 2026-11-09). 1단계보다 어려운 첫 단위 값부터 [reachable]을 쉬운 쪽으로 단위에 맞춘 값까지다.
     * 단위는 기록·시간 1분, 거리 0.1km다. 범위 안에 단위에 맞는 값이 없으면 null이다.
     */
    private fun inputRange(
        kind: JourneyKind,
        first: Goal,
        reachable: Goal,
    ): JourneyGoalRange? {
        val hardest = alignEasier(kind, reachable)
        return when {
            kind == JourneyKind.REDUCE -> {
                val record = requireNotNull(first.targetTimeMs)
                val easiest = first.copy(targetTimeMs = Math.floorDiv(record - 1, MINUTE_MS) * MINUTE_MS)
                JourneyGoalRange(easiest, hardest, JourneyGoalUnit.MINUTE).takeIf { hardest.targetTimeMs!! <= easiest.targetTimeMs!! }
            }

            isHoldDuration(kind, first) -> {
                val duration = requireNotNull(first.durationMs)
                val easiest = first.copy(durationMs = (Math.floorDiv(duration, MINUTE_MS) + 1) * MINUTE_MS)
                JourneyGoalRange(easiest, hardest, JourneyGoalUnit.MINUTE).takeIf { hardest.durationMs!! >= easiest.durationMs!! }
            }

            // 늘리기와 거리 버티기는 거리를 0.1km 단위로 받는다.
            else -> {
                val distance = requireNotNull(first.distanceMeters)
                val easiest = first.copy(distanceMeters = (floor(distance / TENTH_KM_METERS + config.tolerance) + 1) * TENTH_KM_METERS)
                JourneyGoalRange(easiest, hardest, JourneyGoalUnit.TENTH_KM).takeIf {
                    hardest.distanceMeters!! >= easiest.distanceMeters!! - config.tolerance
                }
            }
        }
    }

    /** 입력 단위에 맞추되 쉬운 쪽으로 옮긴다. 기록은 1분 올림, 버티기 시간은 1분 내림, 거리는 0.1km 내림이다. */
    private fun alignEasier(
        kind: JourneyKind,
        goal: Goal,
    ): Goal =
        when {
            kind == JourneyKind.REDUCE -> {
                val record = requireNotNull(goal.targetTimeMs)
                goal.copy(targetTimeMs = Math.floorDiv(record + MINUTE_MS - 1, MINUTE_MS) * MINUTE_MS)
            }

            isHoldDuration(kind, goal) -> {
                goal.copy(durationMs = Math.floorDiv(requireNotNull(goal.durationMs), MINUTE_MS) * MINUTE_MS)
            }

            else -> {
                goal.copy(distanceMeters = floorTo(requireNotNull(goal.distanceMeters), TENTH_KM_METERS))
            }
        }

    /** 직접 입력 단위에 맞는지. 줄이기 기록·시간 버티기는 정분, 늘리기·거리 버티기 거리는 0.1km 배수다. */
    private fun isAligned(
        kind: JourneyKind,
        goal: Goal,
    ): Boolean =
        when {
            kind == JourneyKind.REDUCE -> {
                requireNotNull(goal.targetTimeMs) % MINUTE_MS == 0L
            }

            isHoldDuration(kind, goal) -> {
                requireNotNull(goal.durationMs) % MINUTE_MS == 0L
            }

            else -> {
                val steps = requireNotNull(goal.distanceMeters) / TENTH_KM_METERS
                abs(steps - Math.round(steps)) <= config.tolerance
            }
        }

    private fun isHoldDuration(
        kind: JourneyKind,
        goal: Goal,
    ): Boolean = kind == JourneyKind.HOLD && goal.axis == Axis.DURATION

    /** 어려운 정도. 클수록 어렵다. 늘리기는 거리, 줄이기는 기록이 빠를수록, 버티기는 시간·거리다. */
    private fun difficulty(
        kind: JourneyKind,
        goal: Goal,
    ): Double =
        when (kind) {
            JourneyKind.EXTEND -> requireNotNull(goal.distanceMeters)
            JourneyKind.REDUCE -> -requireNotNull(goal.targetTimeMs).toDouble()
            JourneyKind.HOLD -> holdValue(goal)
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

// 여정 목표 직접 입력 단위(FR-010). 기록·시간 1분, 거리 0.1km.
private const val MINUTE_MS = 60_000L
private const val TENTH_KM_METERS = 100.0
