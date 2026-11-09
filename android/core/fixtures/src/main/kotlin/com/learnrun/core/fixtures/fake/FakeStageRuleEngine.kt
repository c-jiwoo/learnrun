package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.StageRuleEngineImpl

/**
 * 저장 트랜잭션 검증용 fake rule(T051·T222). 첫 사다리 계산은 실제 규칙을 쓰고 id만 주입한다.
 * - 1.6.0 첫 여정도 함께 만든다(DURATION·DISTANCE 축만). 004 여정 규칙(004 T108) 전이라 종류는 고른 목표로만 정한다.
 *   DURATION에 거리, DISTANCE에 목표 기록이 있으면 늘리기·줄이기, 없으면 버티기다.
 * - [topStage]면 상태 저장 검증용으로 도전 목표를 비운다.
 * - 출발 전 평가는 상태·예약을 바꾸지 않는다.
 * - 미구현 판정은 기존 판정과 스테이지 상태를 보존한다.
 */
class FakeStageRuleEngine(
    private val idGenerator: IdGenerator,
    private val topStage: Boolean = false,
) : StageRuleEngine {
    override fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
    ): StartDecision = StartDecision(state, reservations, replacement = null)

    override fun applyJudgement(
        state: StageState,
        run: RunRecord,
    ): StageDecision =
        StageDecision(
            judgement = run.judgement,
            stageState = null,
        )

    override fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
        clock: Clock,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
    ): InitialLadder {
        val initial = StageRuleEngineImpl().createInitialLadder(reservation, choice, weeklyFrequency, clock)
        val id = idGenerator.newId()
        return initial.copy(
            ladderId = id,
            ladder = initial.ladder.copy(id = id),
            challengeGoal = if (topStage) null else initial.challengeGoal,
            journey = firstJourney(reservation, journeyGoal, id, initial),
        )
    }

    private fun firstJourney(
        reservation: LadderReservation,
        journeyGoal: Goal?,
        ladderId: Id,
        initial: InitialLadder,
    ): Journey? {
        val axis = reservation.axis
        // 이전 기록 축(RECORD)은 여정을 만들지 않는다.
        if (axis != Axis.DURATION && axis != Axis.DISTANCE) return null
        val base = reservation.goal ?: journeyGoal ?: reservation.recommendedFirstGoal
        val fixed =
            when (axis) {
                Axis.DISTANCE -> Goal(axis, distanceMeters = base.distanceMeters)
                else -> Goal(axis, durationMs = base.durationMs)
            }
        val kind =
            when {
                axis == Axis.DURATION && journeyGoal?.distanceMeters != null -> JourneyKind.EXTEND
                axis == Axis.DISTANCE && journeyGoal?.targetTimeMs != null -> JourneyKind.REDUCE
                else -> JourneyKind.HOLD
            }
        return Journey(
            id = idGenerator.newId(),
            userId = reservation.userId,
            kind = kind,
            axis = axis,
            fixedGoal = fixed,
            finalGoal = if (kind == JourneyKind.HOLD) fixed else requireNotNull(journeyGoal),
            ladderId = ladderId,
            stageCount = initial.ladder.maxStageNumber.coerceIn(1, Journey.MAX_STAGE_COUNT),
            startBasis = JourneyStartBasis.MEASUREMENT,
            startBasisId = reservation.measurementId,
            startedAt = initial.ladder.appliedAt,
            endedAt = null,
            endReason = null,
        )
    }
}
