package com.learnrun.core.data.stage

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.JudgementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext

/** 호출 측의 Room 트랜잭션 안에서만 사용한다. 오래된 외부 판정 결과는 저장 입력으로 쓰지 않는다. */
internal suspend fun LearnRunDatabase.recomputeJudgement(
    userId: Id,
    run: RunRecord,
    engine: StageRuleEngine,
    clock: Clock,
): DomainResult<StageDecision> {
    val now = clock.now()
    val zone = clock.zoneId()
    if (run.kind == RunKind.ASSESSMENT) {
        // StageRuleEngine의 기존 port는 non-null StageState를 요구한다. 측정은 상태 없이 확정한다.
        return DomainResult.Success(JudgementRule().apply(null, run, JudgementContext(null, null, now)))
    }
    val owner = userId.toString()
    val state = stageDao().getStage(owner)?.toDomain() ?: return unavailableJudgement()
    val ladder = stageLadderDao().get(state.ladderId.toString())?.toDomain() ?: return unavailableJudgement()
    if (state.userId != userId || ladder.userId != userId ||
        state.validate().getOrNull() == null || ladder.validate().getOrNull() == null
    ) {
        return unavailableJudgement()
    }
    val step =
        try {
            LadderCalculator().stepAt(ladder, state.currentStageNumber)
        } catch (_: IllegalArgumentException) {
            null
        } ?: return unavailableJudgement()
    if (state.axis != ladder.axis || state.firstStageNumber != ladder.firstStageNumber ||
        state.firstStageGoal != ladder.firstStageGoal || state.maintenanceGoal != step.maintenanceGoal ||
        state.challengeGoal != step.challengeGoal || state.targetPace != step.paceRange
    ) {
        return unavailableJudgement()
    }

    val week = WeekCalendar.weekOf(now, zone)
    val historical = if (run.start.belongingWeek != week) weeklyRunGuideDao().get(owner, run.start.belongingWeek)?.toDomain() else null
    // 과거 빈도는 현재 프로필로 복원할 수 없다. guide가 동기화된 뒤 재시도한다.
    if (run.start.belongingWeek != week && historical == null) return unavailableJudgement()
    val currentGuide = weeklyRunGuideDao().get(owner, week)?.toDomain()
    val frequency = currentGuide?.weeklyFrequency ?: userProfileDao().get(owner)?.toDomain()?.weeklyFrequency
    if (frequency == null || frequency !in UserProfile.WEEKLY_FREQUENCY) return unavailableJudgement()
    val savedCursor = stageRuleCursorDao().get(owner)
    val reservations = stageDao().listReservations(owner).map { it.toDomain() }
    val evaluationClock =
        object : Clock {
            override fun now() = now

            override fun zoneId() = zone
        }
    val preparation =
        engine.prepare(
            state,
            reservations,
            evaluationClock,
            WeeklyPreparationContext(
                frequency,
                currentGuide,
                savedCursor?.let { StageRuleCursor(userId, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId) },
            ),
        )
    val preparedState = preparation.stageState ?: return unavailableJudgement()
    val preparedGuide = preparation.weeklyGuide ?: currentGuide ?: return unavailableJudgement()
    // 여기서는 주간 평가만 저장한다. 교체·예약 변경은 해당 출발/교체 구현이 맡는다.
    if (preparation.reservations != reservations || preparation.replacement != null ||
        preparedGuide.userId != userId || preparedGuide.weekStart != week || preparedGuide.validate().getOrNull() == null ||
        (currentGuide != null && preparedGuide != currentGuide) ||
        preparedState != state.copy(belongingWeek = week, weeklyCompletedRuns = preparedGuide.completedRuns) ||
        preparation.cursor?.let { it.userId != userId || it.lastEvaluatedWeek != week || it.zoneId != zone } == true
    ) {
        return unavailableJudgement()
    }

    val guide = historical ?: preparedGuide
    if (guide.userId != userId || guide.validate().getOrNull() == null) return unavailableJudgement()
    val decision = engine.applyJudgement(preparedState, run, JudgementContext(ladder, guide, now))
    if (decision.judgement.status == JudgementStatus.PENDING) return DomainResult.Success(decision)
    // 인정했는데 guide 변경분을 빠뜨린 엔진 결과를 최종 판정으로 저장하지 않는다.
    val recognized = decision.weeklyGuide ?: guide
    if (decision.judgement.stageRunRecognized == true && run.id !in recognized.recognizedRunIds) return unavailableJudgement()
    val finalState = decision.stageState ?: preparedState
    if (decision.judgement.promotionApplied) {
        val promoted =
            try {
                LadderCalculator().stepAt(ladder, finalState.currentStageNumber)
            } catch (_: IllegalArgumentException) {
                null
            } ?: return unavailableJudgement()
        if (finalState.maintenanceGoal != promoted.maintenanceGoal || finalState.challengeGoal != promoted.challengeGoal ||
            finalState.targetPace != promoted.paceRange
        ) {
            return unavailableJudgement()
        }
    }
    val currentCount = if (guide.weekStart == week) recognized.completedRuns else preparedGuide.completedRuns
    if (finalState.belongingWeek != week || finalState.weeklyCompletedRuns != currentCount) return unavailableJudgement()
    val finalDecision = decision.copy(stageState = finalState.takeIf { it != state })
    return validateJudgementDecision(userId, run, finalDecision).map {
        preparation.weeklyGuide?.takeIf { it != currentGuide }?.let { weeklyRunGuideDao().merge(it.toEntity()) }
        preparation.cursor?.let {
            val cursor = StageRuleCursorEntity(owner, it.lastEvaluatedAt, it.lastEvaluatedWeek, it.zoneId)
            if (cursor != savedCursor) stageRuleCursorDao().upsert(cursor)
        }
        finalDecision
    }
}

/** 규칙 엔진/기존 fixture 어느 경로에서도 소유자·최종 값 검증을 통과한 변경만 쓴다. */
internal suspend fun LearnRunDatabase.validateJudgementDecision(
    userId: Id,
    run: RunRecord,
    decision: StageDecision,
    allowLegacyJudgementOnly: Boolean = false,
): DomainResult<Unit> {
    val state = stageDao().getStage(userId.toString())?.toDomain()
    val updated = decision.stageState
    // 기존 샘플은 기반 상태를 먼저 넣고 과거 형식의 판정만 복원한다. 상태·guide 변경에는 적용하지 않는다.
    val legacyJudgementOnly = allowLegacyJudgementOnly && updated == null && decision.weeklyGuide == null
    val legacyAssessment = legacyJudgementOnly && run.kind == RunKind.ASSESSMENT && decision.judgement.stageRunRecognized == null
    if (decision.judgement.promotionApplied && run.kind != RunKind.CHALLENGE) {
        return validationFailure(ValidationCodes.NOT_ALLOWED, "judgement.promotionApplied")
    }
    if (updated != null) {
        val valid = updated.validate()
        if (valid is DomainResult.Failure) return valid
        if (updated.userId != userId || (
                state != null &&
                    (updated.ladderId != state.ladderId || updated.currentStageNumber < state.currentStageNumber)
            )
        ) {
            return validationFailure(ValidationCodes.MISMATCH, "stageState")
        }
        if (state != null) {
            // 주간 캐시 이외의 상태 변경은 실제 승급에서만 허용한다.
            val promoted = decision.judgement.promotionApplied
            val expected =
                state.copy(
                    currentStageNumber = if (promoted) updated.currentStageNumber else state.currentStageNumber,
                    reachedAt = if (promoted) decision.judgement.finalizedAt ?: state.reachedAt else state.reachedAt,
                    maintenanceGoal = if (promoted) updated.maintenanceGoal else state.maintenanceGoal,
                    challengeGoal = if (promoted) updated.challengeGoal else state.challengeGoal,
                    targetPace = if (promoted) updated.targetPace else state.targetPace,
                    weeklyCompletedRuns = updated.weeklyCompletedRuns,
                    belongingWeek = updated.belongingWeek,
                )
            if (updated != expected) return validationFailure(ValidationCodes.MISMATCH, "stageState")
        }
    }
    if (decision.judgement.promotionApplied && !legacyJudgementOnly &&
        (
            updated == null || state == null || updated.currentStageNumber <= state.currentStageNumber ||
                updated.currentStageNumber != run.start.challengeStageNumber || updated.ladderId != run.start.ladderId
        )
    ) {
        return validationFailure(ValidationCodes.MISMATCH, "promotionApplied")
    }
    val guide = decision.weeklyGuide
    if (guide != null) {
        val valid = guide.validate()
        if (valid is DomainResult.Failure) return valid
        val stored = weeklyRunGuideDao().get(userId.toString(), run.start.belongingWeek)?.toDomain()
        if (guide.userId != userId || guide.weekStart != run.start.belongingWeek ||
            decision.judgement.stageRunRecognized != true || run.id !in guide.recognizedRunIds ||
            (stored != null && guide != stored.copy(recognizedRunIds = stored.recognizedRunIds + run.id, updatedAt = guide.updatedAt))
        ) {
            return validationFailure(ValidationCodes.MISMATCH, "weeklyGuide")
        }
    }
    if ((decision.judgement.stageRunRecognized == null && !legacyAssessment) ||
        (run.kind == RunKind.CHALLENGE && decision.judgement.status !in setOf(JudgementStatus.PASSED, JudgementStatus.FAILED)) ||
        (run.kind != RunKind.CHALLENGE && decision.judgement.status != JudgementStatus.NOT_APPLICABLE && !legacyJudgementOnly) ||
        (decision.judgement.promotionApplied && (decision.judgement.stageRunRecognized != true || run.report?.passed != true))
    ) {
        return validationFailure(ValidationCodes.MISMATCH, "judgement")
    }
    if (run.kind == RunKind.ASSESSMENT &&
        (
            updated != null || guide != null || (decision.judgement.stageRunRecognized != false && !legacyAssessment) ||
                decision.judgement.status != JudgementStatus.NOT_APPLICABLE
        )
    ) {
        return validationFailure(ValidationCodes.MISMATCH, "judgement")
    }
    return decision.judgement.validate().map { Unit }
}

private fun unavailableJudgement(): DomainResult.Failure = DomainResult.Failure(DomainError.Unavailable())
