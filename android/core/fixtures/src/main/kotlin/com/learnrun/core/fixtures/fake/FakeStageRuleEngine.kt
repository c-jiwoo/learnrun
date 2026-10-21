package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.InitialLadder
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.StageRuleEngineImpl

/**
 * 저장 트랜잭션 검증용 fake rule(T051). 첫 사다리 계산은 실제 규칙을 쓰고 id만 주입한다.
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
    ): InitialLadder {
        val initial = StageRuleEngineImpl().createInitialLadder(reservation, choice, weeklyFrequency, clock)
        val id = idGenerator.newId()
        return initial.copy(
            ladderId = id,
            ladder = initial.ladder.copy(id = id),
            challengeGoal = if (topStage) null else initial.challengeGoal,
        )
    }
}
