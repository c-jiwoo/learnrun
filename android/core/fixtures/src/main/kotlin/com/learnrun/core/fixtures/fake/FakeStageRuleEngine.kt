package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision

/**
 * 004 규칙 구현 전에 저장 트랜잭션을 검증하려는 fake rule(T051). 실제 단계 계산은 하지 않는다.
 * - 첫 사다리는 1단계, 첫 목표는 선택한 추천 목표, 도전 목표는 첫 목표를 조금 늘린 값이다. [topStage]면 도전 목표가 없다.
 * - 출발 전 평가는 상태·예약을 바꾸지 않는다.
 * - 판정은 상태를 바꾸지 않고 NOT_APPLICABLE로 확정한다.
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
            judgement = Judgement(JudgementStatus.NOT_APPLICABLE, run.endedAt ?: run.startedAt, false, stageRunRecognized = null),
            stageState = null,
        )

    override fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        clock: Clock,
    ): InitialLadder {
        val first = reservation.recommendedFirstGoal
        return InitialLadder(
            ladderId = idGenerator.newId(),
            firstStageNumber = 1,
            firstStageGoal = first,
            challengeGoal = if (topStage) null else first.harder(),
            targetPace = reservation.recommendedPace,
        )
    }

    private fun Goal.harder(): Goal =
        when (axis) {
            Axis.DURATION -> copy(durationMs = durationMs?.plus(STEP_MS))
            Axis.DISTANCE -> copy(distanceMeters = distanceMeters?.plus(STEP_METERS))
            Axis.RECORD -> copy(targetTimeMs = targetTimeMs?.minus(STEP_RECORD_MS)?.coerceAtLeast(1))
            Axis.WEIGHT -> this
        }

    private companion object {
        const val STEP_MS = 300_000L
        const val STEP_METERS = 500.0
        const val STEP_RECORD_MS = 10_000L
    }
}
