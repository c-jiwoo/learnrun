package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.LadderStep
import com.learnrun.core.domain.stage.model.StageLadder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/**
 * 004 FR-006·007·010의 사다리 계산. 저장된 규칙 버전의 수치를 바꾸어 재해석하지 않는다.
 *
 * - stage-2.0.0 여정: [create]([JourneyLadderInput])로 단계 수·첫 칸을 풀고 [createJourney]로 저장할 사다리를 만든다.
 *   [stepAt]은 [JourneyLadderPlan]과 저장된 여정 [StageLadder] 모두 같은 칸 규칙으로 계산한다.
 * - stage-1.0.0 사다리: [stepAt]([StageLadder])이 고정 폭 규칙으로 계산한다. 사다리 교체가 여정 생성으로 옮겨 가기 전까지
 *   기존 [create]도 stage-1.0.0으로 남긴다.
 */
class LadderCalculator(
    private val config: StageRuleConfig = StageRuleConfig.DEFAULT,
) {
    init {
        require(config.ruleVersion == StageRuleConfig.RULE_VERSION) { "Unsupported stage rule version: ${config.ruleVersion}" }
        require(config == StageRuleConfig.DEFAULT) { "Stage rule values must match the immutable ${config.ruleVersion} configuration" }
    }

    private val limit = WorldRecordLimit(config)

    /** stage-1.0.0 고정 폭 사다리 생성. 새 여정은 [create]([JourneyLadderInput])를 쓴다. */
    fun create(
        source: LadderSource,
        axis: Axis,
        targetDistanceMeters: Double?,
        firstGoal: Goal,
        firstPace: PaceRange,
        firstStageNumber: Int,
        basis: LadderBasis,
        clock: Clock,
        appliedProfileGoal: AppliedProfileGoal? = null,
    ): StageLadder {
        require(axis != Axis.WEIGHT) { "WEIGHT is not a running stage axis" }
        require(firstGoal.axis == axis) { "The first goal must match the ladder axis" }
        require(firstStageNumber >= 1) { "The first stage number must be positive" }
        require(source != LadderSource.FIRST_ASSESSMENT || firstStageNumber == 1) { "The first ladder must start at stage 1" }
        require(basis.validate(source) is DomainResult.Success) { "Invalid ladder basis" }
        require(firstPace.validate() is DomainResult.Success) { "Invalid first pace range" }
        require(appliedProfileGoal == null || (appliedProfileGoal.axis == axis && appliedProfileGoal.validate() is DomainResult.Success)) {
            "Invalid applied profile goal"
        }
        if (axis == Axis.RECORD) {
            require(targetDistanceMeters != null && targetDistanceMeters.isFinite() && targetDistanceMeters > 0.0) {
                "A record ladder requires a positive finite target distance"
            }
            require(firstGoal.distanceMeters == targetDistanceMeters) { "The record goal must match the target distance" }
        } else {
            require(targetDistanceMeters == null) { "Only record ladders have a target distance" }
        }

        val goal = clamp(firstGoal)
        require(goal.validate() is DomainResult.Success) { "Invalid first goal" }
        val lastStage = maxStageNumber(goal, firstStageNumber)
        val basisId =
            when (source) {
                LadderSource.FIRST_ASSESSMENT, LadderSource.REASSESSMENT -> requireNotNull(basis.ladderReservationId)
                LadderSource.GOAL_CHANGE -> requireNotNull(basis.goalChangeReservationId ?: basis.profileChangeId)
                LadderSource.NEXT_JOURNEY, LadderSource.LEGACY_RESET -> throw IllegalArgumentException("Unsupported source: $source")
            }
        val now = clock.now()
        return StageLadder(
            id = LadderIds.create(basis.userId, basisId),
            userId = basis.userId,
            axis = axis,
            targetDistanceMeters = targetDistanceMeters,
            source = source,
            ladderReservationId = basis.ladderReservationId,
            goalChangeReservationId = basis.goalChangeReservationId,
            basisRunId = basis.basisRunId,
            basisMeasurementId = basis.basisMeasurementId,
            firstStageNumber = firstStageNumber,
            firstStageGoal = goal,
            firstPaceRange = firstPace,
            maxStageNumber = lastStage,
            ruleVersion = StageRuleConfig.LEGACY_RULE_VERSION,
            createdAt = now,
            appliedAt = now,
            revision = 0L,
            updatedAt = now,
            profileChangeId = basis.profileChangeId,
            appliedProfileGoal = appliedProfileGoal,
        )
    }

    /**
     * stage-2.0.0 여정 사다리 생성(stage-interfaces §5). [plan]은 `JourneyRules`가 푼 값이고 그대로 옮긴다.
     * id는 기존과 같이 소유자 + source별 근거 id의 UUIDv5, 001 `Journey` id는 [LadderIds.journeyId]다.
     * 여정 번호는 [previous] 여정 번호 + 1이며 첫 여정은 1이다.
     */
    fun createJourney(
        plan: JourneyLadderPlan,
        source: LadderSource,
        previous: StageLadder?,
        finalTarget: Goal?,
        intermediateGoal: Boolean,
        basis: LadderBasis,
        clock: Clock,
        appliedProfileGoal: AppliedProfileGoal? = null,
    ): StageLadder {
        require(plan.ruleVersion == config.ruleVersion) { "Unsupported journey rule version: ${plan.ruleVersion}" }
        require(basis.validate(source) is DomainResult.Success) { "Invalid ladder basis" }
        require(
            previous == null || (previous.isJourney && previous.userId == basis.userId),
        ) { "The previous journey must belong to the user" }
        require((previous == null) == (source == LadderSource.FIRST_ASSESSMENT || source == LadderSource.LEGACY_RESET)) {
            "Only the first journey has no previous journey"
        }
        val id =
            when (source) {
                LadderSource.FIRST_ASSESSMENT, LadderSource.REASSESSMENT -> {
                    LadderIds.create(basis.userId, requireNotNull(basis.ladderReservationId))
                }

                LadderSource.GOAL_CHANGE -> {
                    LadderIds.create(basis.userId, requireNotNull(basis.goalChangeReservationId ?: basis.profileChangeId))
                }

                LadderSource.NEXT_JOURNEY -> {
                    LadderIds.create(basis.userId, requireNotNull(basis.profileChangeId))
                }

                // 근거 id가 "legacy-reset:" + 측정 id라 측정 근거 여정과 id가 겹치지 않는다(research §2).
                LadderSource.LEGACY_RESET -> {
                    LadderIds.legacyResetId(basis.userId, requireNotNull(basis.basisMeasurementId))
                }
            }
        val now = clock.now()
        val ladder =
            StageLadder(
                id = id,
                userId = basis.userId,
                axis = plan.axis,
                targetDistanceMeters = plan.targetDistanceMeters,
                source = source,
                ladderReservationId = basis.ladderReservationId,
                goalChangeReservationId = basis.goalChangeReservationId,
                basisRunId = basis.basisRunId,
                basisMeasurementId = basis.basisMeasurementId,
                firstStageNumber = 1,
                firstStageGoal = plan.firstStageGoal,
                firstPaceRange = plan.firstPaceRange,
                maxStageNumber = plan.maxStageNumber,
                ruleVersion = plan.ruleVersion,
                createdAt = now,
                appliedAt = now,
                revision = 0L,
                updatedAt = now,
                profileChangeId = basis.profileChangeId,
                appliedProfileGoal = appliedProfileGoal,
                journeyId = LadderIds.journeyId(id),
                journeyIndex = (previous?.journeyIndex ?: 0) + 1,
                kind = plan.kind,
                fixedDurationMs = plan.fixedDurationMs,
                finalTargetDistanceMeters = finalTarget?.distanceMeters?.takeIf { plan.axis == Axis.DURATION },
                finalTargetRecordMs = finalTarget?.targetTimeMs?.takeIf { plan.axis == Axis.DISTANCE },
                journeyGoal = plan.journeyGoal,
                intermediateGoal = intermediateGoal,
                previousLadderId = previous?.id,
                startVdot = plan.startVdot,
                firstGap = plan.firstGap,
            )
        val checked = ladder.validate()
        require(checked is DomainResult.Success) { "Invalid journey ladder: $checked" }
        return ladder
    }

    /**
     * 저장된 사다리의 n단계. stage-2.0.0 이상 여정은 여정 필드를 [JourneyLadderPlan]으로 옮겨 칸 규칙으로 계산하고,
     * stage-1.0.0은 고정 폭 규칙으로 계산한다.
     */
    fun stepAt(
        ladder: StageLadder,
        n: Int,
    ): LadderStep? {
        if (ladder.isJourney) {
            require(ladder.validate() is DomainResult.Success) { "Invalid stored journey ladder" }
            return stepAt(planOf(ladder), n)
        }
        require(ladder.ruleVersion == StageRuleConfig.LEGACY_RULE_VERSION) { "Unsupported stage rule version: ${ladder.ruleVersion}" }
        require(ladder.validate() is DomainResult.Success) { "Invalid stored ladder" }
        require(ladder.maxStageNumber == maxStageNumber(ladder.firstStageGoal, ladder.firstStageNumber)) {
            "Stored maximum stage does not match ${ladder.ruleVersion}"
        }
        if (n !in ladder.firstStageNumber..ladder.maxStageNumber) return null

        val offset = n - ladder.firstStageNumber
        var goal = ladder.firstStageGoal
        repeat(offset) { goal = nextGoal(goal) }
        val isMaxStage = n == ladder.maxStageNumber
        return LadderStep(
            stageNumber = n,
            maintenanceGoal = goal,
            challengeGoal = if (isMaxStage) null else nextGoal(goal),
            paceRange = paceAt(ladder, goal, offset),
            isMaxStage = isMaxStage,
        )
    }

    /**
     * FR-007 여정 생성. 칸 k(k단계 → k+1단계) 크기는 첫 칸 × q^(k−1)이고, HOLD는 직전 값에 대한 비율, EXTEND·REDUCE는 VDOT 차이다.
     * 30단계에서 시작해 마지막 칸이 하한보다 작으면 단계 수를 하나씩 줄여 다시 푼다. 30단계로도 첫 칸이 상한을 넘으면
     * [JourneyGoalUnreachableException]을 던져 중간 목표를 고르게 한다. 최종 목표가 없으면 첫 칸을 상한으로 두고
     * 30단계 또는 FR-010 상한(42.195km·세계 기록 기준)에 먼저 닿는 단계까지 만든다.
     */
    fun create(input: JourneyLadderInput): JourneyLadderPlan {
        validateJourney(input)
        return when (input.kind) {
            JourneyKind.HOLD -> createHold(input)
            JourneyKind.EXTEND, JourneyKind.REDUCE -> createScored(input)
        }
    }

    /**
     * [input]의 1단계에서 30단계·첫 칸 상한으로 닿을 수 있는 가장 어려운 여정 목표(FR-010 중간 목표 범위의 끝).
     * 버티기는 첫 칸 10%로 30단계를 쌓은 값(시간 1초·거리 10m 내림, 고정값을 넘지 않음), 늘리기·줄이기는 최종 목표 없이 만든
     * 여정의 마지막 단계(FR-010 상한에 먼저 닿으면 그 값)다. [input]의 여정 목표 값은 읽지 않는다.
     */
    fun reachableGoal(input: JourneyLadderInput): Goal {
        validateJourney(input)
        return when (input.kind) {
            JourneyKind.HOLD -> {
                val start = holdValue(input.axis, input.firstStageGoal)
                val reach = holdValues(start, config.maxStagesPerLadder, config.holdFirstGapMaxRatio, holdFloor(input.axis)).last()
                val fixed = input.fixedDurationMs?.toDouble() ?: requireNotNull(input.targetDistanceMeters)
                if (reach >= fixed - config.tolerance) {
                    if (input.axis == Axis.DURATION) {
                        Goal(Axis.DURATION, durationMs = input.fixedDurationMs)
                    } else {
                        Goal(Axis.DISTANCE, distanceMeters = input.targetDistanceMeters)
                    }
                } else {
                    holdGoal(input.axis, reach)
                }
            }

            JourneyKind.EXTEND, JourneyKind.REDUCE -> {
                openEndedScored(input, scoreOf(input, input.firstStageGoal)).third
            }
        }
    }

    /** 여정 n단계. n = 1은 1단계 목표, n = maxStageNumber는 여정 목표 그대로이며 그 사이만 칸 규칙으로 계산한다. */
    fun stepAt(
        plan: JourneyLadderPlan,
        n: Int,
    ): LadderStep? {
        require(plan.ruleVersion == config.ruleVersion) { "Unsupported journey rule version: ${plan.ruleVersion}" }
        require(plan.maxStageNumber in 1..config.maxStagesPerLadder) { "Invalid journey stage count" }
        require(plan.firstGap.isFinite() && plan.firstGap >= 0.0) { "Invalid journey first gap" }
        require(plan.kind == JourneyKind.HOLD || plan.startVdot?.isFinite() == true) { "A scored journey requires startVdot" }
        if (n !in 1..plan.maxStageNumber) return null

        val goal = journeyGoalAt(plan, n)
        val isMaxStage = n == plan.maxStageNumber
        return LadderStep(
            stageNumber = n,
            maintenanceGoal = goal,
            challengeGoal = if (isMaxStage) null else journeyGoalAt(plan, n + 1),
            paceRange = journeyPaceAt(plan, goal, n),
            isMaxStage = isMaxStage,
        )
    }

    /** 저장된 여정 필드를 계산 값으로 옮긴다. DISTANCE 여정의 고정 거리는 targetDistanceMeters 자리에 있다. */
    private fun planOf(ladder: StageLadder): JourneyLadderPlan =
        JourneyLadderPlan(
            kind = requireNotNull(ladder.kind),
            axis = ladder.axis,
            fixedDurationMs = ladder.fixedDurationMs,
            targetDistanceMeters = ladder.targetDistanceMeters,
            firstStageGoal = ladder.firstStageGoal,
            journeyGoal = requireNotNull(ladder.journeyGoal),
            startVdot = ladder.startVdot,
            firstGap = requireNotNull(ladder.firstGap),
            maxStageNumber = ladder.maxStageNumber,
            firstPaceRange = ladder.firstPaceRange,
            ruleVersion = ladder.ruleVersion,
        )

    private fun validateJourney(input: JourneyLadderInput) {
        require(input.kind.accepts(input.axis)) { "${input.kind} journeys do not use the ${input.axis} axis" }
        require(input.firstPaceRange.validate() is DomainResult.Success) { "Invalid first pace range" }
        when (input.axis) {
            Axis.DURATION -> {
                val fixed = requireNotNull(input.fixedDurationMs) { "A duration journey requires fixedDurationMs" }
                require(fixed in config.minDurationMs..config.maxDurationMs) { "The fixed duration is out of range" }
                require(input.targetDistanceMeters == null) { "A duration journey has no fixed distance" }
            }

            Axis.DISTANCE -> {
                val fixed = requireNotNull(input.targetDistanceMeters) { "A distance journey requires targetDistanceMeters" }
                val inRange = fixed.isFinite() && fixed in config.minDistanceMeters..config.maxDistanceMeters
                require(inRange) { "The fixed distance is out of range" }
                require(input.fixedDurationMs == null) { "A distance journey has no fixed duration" }
            }

            else -> {
                throw IllegalArgumentException("${input.axis} is not a journey axis")
            }
        }
        val first = input.firstStageGoal
        val goal = input.journeyGoal
        require(first.axis == input.axis && goal?.axis?.equals(input.axis) != false) { "Journey goals must match the axis" }
        require(first.validate() is DomainResult.Success && goal?.validate() !is DomainResult.Failure) { "Invalid journey goal" }
        when (input.kind) {
            JourneyKind.EXTEND -> {
                val fixed = requireNotNull(input.fixedDurationMs)
                listOfNotNull(first, goal).forEach {
                    require(it.durationMs == fixed) { "An extend goal must keep the fixed duration" }
                    val distance = requireNotNull(it.distanceMeters) { "An extend goal requires a distance" }
                    require(distance <= config.maxDistanceMeters && limit.isDistanceInRange(fixed, distance)) {
                        "The extend distance is outside the FR-010 range"
                    }
                }
                require(goal == null || requireNotNull(goal.distanceMeters) >= requireNotNull(first.distanceMeters)) {
                    "The journey goal must not be easier than the first stage"
                }
            }

            JourneyKind.REDUCE -> {
                val fixed = requireNotNull(input.targetDistanceMeters)
                listOfNotNull(first, goal).forEach {
                    require(it.distanceMeters == fixed) { "A reduce goal must keep the fixed distance" }
                    val record = requireNotNull(it.targetTimeMs) { "A reduce goal requires a record" }
                    require(record >= config.minRecordMs && limit.isRecordInRange(fixed, record)) {
                        "The reduce record is outside the FR-010 range"
                    }
                }
                require(goal == null || requireNotNull(goal.targetTimeMs) <= requireNotNull(first.targetTimeMs)) {
                    "The journey goal must not be easier than the first stage"
                }
            }

            JourneyKind.HOLD -> {
                requireNotNull(goal) { "A hold journey requires the journey goal" }
                require(first.targetTimeMs == null && goal.targetTimeMs == null) { "A hold goal has no record" }
                if (input.axis == Axis.DURATION) {
                    require(first.distanceMeters == null && goal.distanceMeters == null) { "A duration hold goal has no distance" }
                }
                val start = holdValue(input.axis, first)
                val end = holdValue(input.axis, goal)
                val fixed = input.fixedDurationMs?.toDouble() ?: requireNotNull(input.targetDistanceMeters)
                require(start > 0.0 && start <= end && end <= fixed) { "A hold journey must grow from the first stage to the fixed value" }
            }
        }
    }

    private fun createHold(input: JourneyLadderInput): JourneyLadderPlan {
        val goal = requireNotNull(input.journeyGoal)
        val start = holdValue(input.axis, input.firstStageGoal)
        val end = holdValue(input.axis, goal)
        val floor = holdFloor(input.axis)
        val q = config.gapDecayRatio
        var solved: Pair<Int, Double>? = null
        if (end - start <= config.tolerance) {
            require(goal == input.firstStageGoal) { "A single-stage journey must end at the first stage" }
            solved = 1 to 0.0
        } else {
            for (stages in config.maxStagesPerLadder downTo 2) {
                if (holdValues(start, stages, 0.0, floor).last() > end + config.tolerance) continue
                if (holdValues(start, stages, config.holdFirstGapMaxRatio, floor).last() < end - config.tolerance) {
                    throw JourneyGoalUnreachableException("The hold goal is not reachable within ${config.maxStagesPerLadder} stages")
                }
                val gap = bisect(0.0, config.holdFirstGapMaxRatio) { holdValues(start, stages, it, floor).last() >= end }
                if (gap * q.pow(stages - 2) >= config.holdGapMinRatio - config.tolerance) {
                    solved = stages to gap
                    break
                }
            }
        }
        // 남은 차이가 칸 하한보다 작아 어떤 단계 수로도 하한을 지킬 수 없으면 한 칸으로 여정 목표까지 간다.
        val (stages, gap) = solved ?: (2 to (end - start) / start)
        return JourneyLadderPlan(
            kind = input.kind,
            axis = input.axis,
            fixedDurationMs = input.fixedDurationMs,
            targetDistanceMeters = input.targetDistanceMeters,
            firstStageGoal = input.firstStageGoal,
            journeyGoal = goal,
            startVdot = null,
            firstGap = gap,
            maxStageNumber = stages,
            firstPaceRange = input.firstPaceRange,
            ruleVersion = config.ruleVersion,
        )
    }

    private fun createScored(input: JourneyLadderInput): JourneyLadderPlan {
        val first = input.firstStageGoal
        val startVdot = scoreOf(input, first)
        val target = input.journeyGoal
        val (stages, gap, goal) =
            if (target != null) {
                val (stages, gap) = solveScoredGaps(scoreOf(input, target) - startVdot, first == target)
                Triple(stages, gap, target)
            } else {
                openEndedScored(input, startVdot)
            }
        return JourneyLadderPlan(
            kind = input.kind,
            axis = input.axis,
            fixedDurationMs = input.fixedDurationMs,
            targetDistanceMeters = input.targetDistanceMeters,
            firstStageGoal = first,
            journeyGoal = goal,
            startVdot = startVdot,
            firstGap = gap,
            maxStageNumber = stages,
            firstPaceRange = input.firstPaceRange,
            ruleVersion = config.ruleVersion,
        )
    }

    /** `Σ_{k=0}^{N−2} x·q^k = delta`의 등비합을 닫힌 식으로 풀고, 마지막 칸이 하한 이상인 가장 큰 N을 고른다. */
    private fun solveScoredGaps(
        delta: Double,
        sameGoal: Boolean,
    ): Pair<Int, Double> {
        require(delta >= -config.tolerance) { "The journey goal must not be easier than the first stage" }
        if (delta <= config.tolerance) {
            require(sameGoal) { "A single-stage journey must end at the first stage" }
            return 1 to 0.0
        }
        val q = config.gapDecayRatio
        for (stages in config.maxStagesPerLadder downTo 2) {
            val gap = delta * (1.0 - q) / (1.0 - q.pow(stages - 1))
            if (gap * q.pow(stages - 2) >= config.vdotGapMin - config.tolerance) {
                if (gap > config.vdotFirstGapMax + config.tolerance) {
                    throw JourneyGoalUnreachableException("The journey goal is not reachable within ${config.maxStagesPerLadder} stages")
                }
                return stages to gap
            }
        }
        // 목표 차이가 칸 하한보다 작으면 한 칸으로 여정 목표까지 간다.
        return 2 to delta
    }

    /** 최종 목표가 없으면 첫 칸을 상한으로 두고, FR-010 상한에 먼저 닿으면 그 값을 마지막 단계로 삼는다. */
    private fun openEndedScored(
        input: JourneyLadderInput,
        startVdot: Double,
    ): Triple<Int, Double, Goal> {
        val gap = config.vdotFirstGapMax
        val first = input.firstStageGoal
        if (atScoredLimit(input, first)) return Triple(1, 0.0, first)
        var last = first
        for (stage in 2..config.maxStagesPerLadder) {
            val raw = scoredGoal(input, startVdot + gapSum(gap, stage))
            val capped = capScored(input, raw)
            last = capped
            if (atScoredLimit(input, capped)) return Triple(stage, gap, capped)
        }
        return Triple(config.maxStagesPerLadder, gap, last)
    }

    private fun journeyGoalAt(
        plan: JourneyLadderPlan,
        n: Int,
    ): Goal =
        when (n) {
            1 -> {
                plan.firstStageGoal
            }

            plan.maxStageNumber -> {
                plan.journeyGoal
            }

            else -> {
                when (plan.kind) {
                    JourneyKind.HOLD -> {
                        val start = holdValue(plan.axis, plan.firstStageGoal)
                        val value = holdValues(start, n, plan.firstGap, holdFloor(plan.axis)).last()
                        holdGoal(plan.axis, value)
                    }

                    JourneyKind.EXTEND, JourneyKind.REDUCE -> {
                        val vdot = requireNotNull(plan.startVdot) + gapSum(plan.firstGap, n)
                        scoredGoal(plan.kind, plan.fixedDurationMs, plan.targetDistanceMeters, vdot)
                    }
                }
            }
        }

    /** FR-007 페이스 범위. HOLD는 1단계 범위, EXTEND는 고정 시간 ÷ 목표 거리, REDUCE는 목표 기록 ÷ 고정 거리를 중심으로 같은 폭을 둔다. */
    private fun journeyPaceAt(
        plan: JourneyLadderPlan,
        goal: Goal,
        n: Int,
    ): PaceRange {
        if (plan.kind == JourneyKind.HOLD || n == 1) return plan.firstPaceRange
        val center =
            when (plan.kind) {
                JourneyKind.EXTEND -> requireNotNull(goal.durationMs).toDouble() / requireNotNull(goal.distanceMeters)
                else -> requireNotNull(goal.targetTimeMs).toDouble() / requireNotNull(goal.distanceMeters)
            }
        val halfWidth = (plan.firstPaceRange.slowSecPerKm - plan.firstPaceRange.fastSecPerKm) / 2.0
        val fast = maxOf(config.recordPaceFloorSecPerKm, center - halfWidth)
        return PaceRange(fastSecPerKm = fast, slowSecPerKm = maxOf(fast, center + halfWidth))
    }

    /** 첫 칸부터 k−1개 칸의 VDOT 합. */
    private fun gapSum(
        firstGap: Double,
        stage: Int,
    ): Double {
        val q = config.gapDecayRatio
        return firstGap * (1.0 - q.pow(stage - 1)) / (1.0 - q)
    }

    private fun scoreOf(
        input: JourneyLadderInput,
        goal: Goal,
    ): Double =
        when (input.kind) {
            JourneyKind.EXTEND -> Vdot.of(requireNotNull(goal.distanceMeters), requireNotNull(input.fixedDurationMs).toDouble())
            else -> Vdot.of(requireNotNull(input.targetDistanceMeters), requireNotNull(goal.targetTimeMs).toDouble())
        }

    private fun scoredGoal(
        input: JourneyLadderInput,
        vdot: Double,
    ): Goal = scoredGoal(input.kind, input.fixedDurationMs, input.targetDistanceMeters, vdot)

    /** 늘리기는 고정 시간 안 목표 거리 10m 내림, 줄이기는 고정 거리 목표 기록 1초 올림. */
    private fun scoredGoal(
        kind: JourneyKind,
        fixedDurationMs: Long?,
        fixedDistanceMeters: Double?,
        vdot: Double,
    ): Goal =
        if (kind == JourneyKind.EXTEND) {
            val fixed = requireNotNull(fixedDurationMs)
            val distance = floorTo(Vdot.distanceMeters(vdot, fixed.toDouble()), config.distanceRoundingMeters)
            Goal(Axis.DURATION, durationMs = fixed, distanceMeters = distance)
        } else {
            val fixed = requireNotNull(fixedDistanceMeters)
            val record = ceilTo(Vdot.durationMs(vdot, fixed), config.timeRoundingMs.toDouble()).toLong()
            Goal(Axis.DISTANCE, distanceMeters = fixed, targetTimeMs = record)
        }

    /** FR-010 상한 안에서 가장 어려운 목표. 늘리기 = 42.195km와 세계 기록 거리 미만의 10m 단위, 줄이기 = 세계 기록보다 느린 1초 단위. */
    private fun scoredLimit(input: JourneyLadderInput): Goal =
        if (input.kind == JourneyKind.EXTEND) {
            val fixed = requireNotNull(input.fixedDurationMs)
            val bound = limit.maxDistanceMeters(fixed)
            var distance = floorTo(bound, config.distanceRoundingMeters)
            if (bound - distance <= config.tolerance) distance -= config.distanceRoundingMeters
            Goal(Axis.DURATION, durationMs = fixed, distanceMeters = minOf(distance, config.maxDistanceMeters))
        } else {
            val fixed = requireNotNull(input.targetDistanceMeters)
            val bound = limit.minRecordMs(fixed)
            var record = ceilTo(bound, config.timeRoundingMs.toDouble())
            if (record - bound <= config.tolerance) record += config.timeRoundingMs
            Goal(Axis.DISTANCE, distanceMeters = fixed, targetTimeMs = maxOf(record.toLong(), config.minRecordMs))
        }

    private fun capScored(
        input: JourneyLadderInput,
        goal: Goal,
    ): Goal {
        val cap = scoredLimit(input)
        return if (isHarderOrEqual(input.kind, goal, cap)) cap else goal
    }

    private fun atScoredLimit(
        input: JourneyLadderInput,
        goal: Goal,
    ): Boolean = isHarderOrEqual(input.kind, goal, scoredLimit(input))

    private fun isHarderOrEqual(
        kind: JourneyKind,
        goal: Goal,
        other: Goal,
    ): Boolean =
        if (kind == JourneyKind.EXTEND) {
            requireNotNull(goal.distanceMeters) >= requireNotNull(other.distanceMeters)
        } else {
            requireNotNull(goal.targetTimeMs) <= requireNotNull(other.targetTimeMs)
        }

    /** 버티기 값 수열. `v(k+1) = v(k) + max(v(k)·x·q^(k−1), 하한)`이며 반올림 전 값이다. */
    private fun holdValues(
        start: Double,
        stages: Int,
        firstGap: Double,
        floor: Double,
    ): List<Double> {
        val q = config.gapDecayRatio
        val values = ArrayList<Double>(stages)
        var value = start
        values += value
        for (k in 0 until stages - 1) {
            value += maxOf(value * firstGap * q.pow(k), floor)
            values += value
        }
        return values
    }

    private fun holdValue(
        axis: Axis,
        goal: Goal,
    ): Double =
        if (axis == Axis.DURATION) {
            requireNotNull(goal.durationMs) { "A duration hold goal requires durationMs" }.toDouble()
        } else {
            requireNotNull(goal.distanceMeters) { "A distance hold goal requires distanceMeters" }
        }

    private fun holdFloor(axis: Axis): Double =
        if (axis == Axis.DURATION) config.holdGapMinDurationMs.toDouble() else config.holdGapMinDistanceMeters

    /** 버티기 시간은 1초, 거리는 10m 단위로 내린다. */
    private fun holdGoal(
        axis: Axis,
        value: Double,
    ): Goal =
        if (axis == Axis.DURATION) {
            Goal(Axis.DURATION, durationMs = floorTo(value, config.timeRoundingMs.toDouble()).toLong())
        } else {
            Goal(Axis.DISTANCE, distanceMeters = floorTo(value, config.distanceRoundingMeters))
        }

    // 부동소수 오차로 경계값이 한 단위 밀리지 않도록 허용 오차만큼 보정해 내림·올림한다.
    private fun floorTo(
        value: Double,
        unit: Double,
    ): Double = floor(value / unit + config.tolerance) * unit

    private fun ceilTo(
        value: Double,
        unit: Double,
    ): Double = ceil(value / unit - config.tolerance) * unit

    /** [isHigh]가 low에서 거짓, high에서 참인 경계를 부동소수 한계까지 좁히고 high 쪽 값을 돌려준다. */
    private inline fun bisect(
        low: Double,
        high: Double,
        isHigh: (Double) -> Boolean,
    ): Double {
        var lo = low
        var hi = high
        repeat(BISECTION_STEPS) {
            val mid = lo + (hi - lo) / 2.0
            if (mid <= lo || mid >= hi) return hi
            if (isHigh(mid)) hi = mid else lo = mid
        }
        return hi
    }

    private fun clamp(goal: Goal): Goal =
        when (goal.axis) {
            Axis.DURATION -> {
                goal.copy(durationMs = requireNotNull(goal.durationMs).coerceIn(config.minDurationMs, config.maxDurationMs))
            }

            Axis.DISTANCE -> {
                val distance = requireNotNull(goal.distanceMeters)
                require(distance.isFinite()) { "The goal distance must be finite" }
                goal.copy(distanceMeters = distance.coerceIn(config.minDistanceMeters, config.maxDistanceMeters))
            }

            Axis.RECORD -> {
                goal.copy(targetTimeMs = requireNotNull(goal.targetTimeMs).coerceAtLeast(config.minRecordMs))
            }

            Axis.WEIGHT -> {
                throw IllegalArgumentException("WEIGHT is not a running stage axis")
            }
        }

    private fun nextGoal(goal: Goal): Goal =
        when (goal.axis) {
            Axis.DURATION -> {
                goal.copy(durationMs = minOf(requireNotNull(goal.durationMs) + config.durationStepMs, config.maxDurationMs))
            }

            Axis.DISTANCE -> {
                goal.copy(distanceMeters = minOf(requireNotNull(goal.distanceMeters) + config.distanceStepMeters, config.maxDistanceMeters))
            }

            Axis.RECORD -> {
                goal.copy(targetTimeMs = maxOf(requireNotNull(goal.targetTimeMs) - config.recordStepMs, config.minRecordMs))
            }

            Axis.WEIGHT -> {
                throw IllegalArgumentException("WEIGHT is not a running stage axis")
            }
        }

    private fun maxStageNumber(
        firstGoal: Goal,
        firstStageNumber: Int,
    ): Int {
        var goal = firstGoal
        var stage = firstStageNumber
        repeat(config.maxStagesPerLadder - 1) {
            val next = nextGoal(goal)
            if (next == goal) return stage
            require(stage < Int.MAX_VALUE) { "The ladder stage number exceeds the supported integer range" }
            stage += 1
            goal = next
        }
        return stage
    }

    private fun paceAt(
        ladder: StageLadder,
        goal: Goal,
        offset: Int,
    ): PaceRange {
        if (ladder.axis != Axis.RECORD || offset == 0) return ladder.firstPaceRange

        val center = requireNotNull(goal.targetTimeMs).toDouble() / requireNotNull(goal.distanceMeters)
        val halfWidth = (ladder.firstPaceRange.slowSecPerKm - ladder.firstPaceRange.fastSecPerKm) / 2.0
        val fast = maxOf(config.recordPaceFloorSecPerKm, center - halfWidth)
        return PaceRange(fastSecPerKm = fast, slowSecPerKm = maxOf(fast, center + halfWidth))
    }

    private companion object {
        const val BISECTION_STEPS = 400
    }
}
