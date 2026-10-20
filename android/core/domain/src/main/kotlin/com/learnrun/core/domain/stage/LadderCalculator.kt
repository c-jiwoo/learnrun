package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.LadderStep
import com.learnrun.core.domain.stage.model.StageLadder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/** 004 FR-006·007·010의 사다리 계산. 저장된 규칙 버전의 수치를 바꾸어 재해석하지 않는다. */
class LadderCalculator(
    private val config: StageRuleConfig = StageRuleConfig.DEFAULT,
) {
    init {
        require(config.ruleVersion == StageRuleConfig.RULE_VERSION) { "Unsupported stage rule version: ${config.ruleVersion}" }
        require(config == StageRuleConfig.DEFAULT) { "Stage rule values must match the immutable ${config.ruleVersion} configuration" }
    }

    fun create(
        source: LadderSource,
        axis: Axis,
        targetDistanceMeters: Double?,
        firstGoal: Goal,
        firstPace: PaceRange,
        firstStageNumber: Int,
        basis: LadderBasis,
        clock: Clock,
    ): StageLadder {
        require(axis != Axis.WEIGHT) { "WEIGHT is not a running stage axis" }
        require(firstGoal.axis == axis) { "The first goal must match the ladder axis" }
        require(firstStageNumber >= 1) { "The first stage number must be positive" }
        require(source != LadderSource.FIRST_ASSESSMENT || firstStageNumber == 1) { "The first ladder must start at stage 1" }
        require(basis.validate(source) is DomainResult.Success) { "Invalid ladder basis" }
        require(firstPace.validate() is DomainResult.Success) { "Invalid first pace range" }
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
                LadderSource.GOAL_CHANGE -> requireNotNull(basis.goalChangeReservationId)
            }
        val now = clock.now()
        return StageLadder(
            id = Id(uuidV5(LADDER_NAMESPACE, "${basis.userId}:$basisId")),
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
            ruleVersion = config.ruleVersion,
            createdAt = now,
            appliedAt = now,
            revision = 0L,
            updatedAt = now,
        )
    }

    fun stepAt(
        ladder: StageLadder,
        n: Int,
    ): LadderStep? {
        require(ladder.ruleVersion == config.ruleVersion) { "Unsupported stage rule version: ${ladder.ruleVersion}" }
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
        // RFC 9562 DNS namespace에서 이름으로 만든 고정 namespace다. 시각·기기·프로세스에 의존하지 않는다.
        val LADDER_NAMESPACE: UUID = uuidV5(UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8"), "learnrun-stage-ladder")

        fun uuidV5(
            namespace: UUID,
            name: String,
        ): UUID {
            val namespaceBytes =
                ByteBuffer
                    .allocate(16)
                    .putLong(namespace.mostSignificantBits)
                    .putLong(namespace.leastSignificantBits)
                    .array()
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update(namespaceBytes)
            val hash = digest.digest(name.toByteArray(Charsets.UTF_8))
            hash[6] = ((hash[6].toInt() and 0x0f) or 0x50).toByte()
            hash[8] = ((hash[8].toInt() and 0x3f) or 0x80).toByte()
            val bytes = ByteBuffer.wrap(hash)
            return UUID(bytes.long, bytes.long)
        }
    }
}
