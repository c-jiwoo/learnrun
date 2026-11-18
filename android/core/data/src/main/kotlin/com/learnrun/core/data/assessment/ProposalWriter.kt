package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.assessment.model.LadderRecommendation
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.JourneyGoalUnreachableException
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.JourneyValidationException
import com.learnrun.core.domain.stage.ProfileStageTarget

/**
 * 측정값으로 첫 여정 추천 기록(AWAITING_SELECTION)을 만들고 저장한다. 유효 측정 저장·목표 변경 뒤 다시 제안에서 같이 쓴다.
 * 여정 계산은 004 [rules]가 하고, 추천 기록에는 004가 "시작" 때 같은 여정을 다시 풀 수 있는 값(여정 종류·축·고정값과 최종 목표·1단계)을 남긴다.
 */
internal class ProposalWriter(
    private val outbox: OutboxWriter,
    private val ids: IdGenerator,
    private val rules: JourneyRules,
) {
    /** [target]은 지금 적용 중인 스테이지 축·목표다. 1.6.0부터 재측정 제안도 확인 즉시 적용(INITIAL_SELECTION)이다. */
    fun create(
        userId: Id,
        measurement: MeasurementResult,
        target: ProfileStageTarget,
    ): DomainResult<LadderReservation> =
        recommend(measurement, target).let { result ->
            when (result) {
                is DomainResult.Failure -> result
                is DomainResult.Success -> DomainResult.Success(reservation(userId, measurement, result.value))
            }
        }

    fun recommend(
        measurement: MeasurementResult,
        target: ProfileStageTarget,
    ): DomainResult<LadderRecommendation> =
        try {
            DomainResult.Success(LadderRecommender.recommend(measurement, target, rules))
        } catch (e: JourneyValidationException) {
            DomainResult.Failure(e.error)
        } catch (_: JourneyGoalUnreachableException) {
            // 004가 중간 목표로도 30단계 안에 닿는 여정을 풀지 못했다. 앱을 멈추지 않고 만들 수 없는 제안으로 돌려준다.
            DomainResult.Failure(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "journeyGoal"))
        }

    /** [recommendation]으로 대기 제안을 만든다. 재측정 새 여정 제안(004 수준 규칙 결과)도 같은 모양으로 남긴다. */
    fun reservation(
        userId: Id,
        measurement: MeasurementResult,
        recommendation: LadderRecommendation,
    ): LadderReservation =
        LadderReservation(
            id = ids.newId(),
            userId = userId,
            measurementId = measurement.id,
            axis = recommendation.fixedValue.axis,
            goal = recommendation.storedGoal(),
            recommendedFirstGoal = recommendation.firstGoal,
            reason = recommendation.reason,
            recommendedPace = recommendation.pace,
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = ReservationBoundary.INITIAL_SELECTION,
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
            journeyKind = recommendation.kind,
        )

    suspend fun save(
        db: LearnRunDatabase,
        userId: Id,
        entityId: Id,
        rows: List<LadderReservation>,
        measurement: MeasurementResult? = null,
    ) = saveFoundationRows(db, outbox, userId, entityId, rows, measurement)
}

/** 추천 기록의 목표. 004가 `ProfileStageTarget.of(axis, goal)`로 다시 읽으므로 최종 목표가 있으면 그 값(고정값 포함), 없으면 고정값이다. */
internal fun LadderRecommendation.storedGoal() = finalTarget ?: fixedValue

/**
 * 추천 기록으로 004 여정을 다시 풀어 화면 값(중간 목표 후보 포함)을 만든다. 1.6.0 전 추천 기록(여정 종류 없음)이나
 * 지금 규칙으로 풀 수 없는 기록이면 null이다.
 */
internal fun LadderReservation.toRecommendation(rules: JourneyRules): LadderRecommendation? {
    val preview = toPreview(rules) ?: return null
    return LadderRecommendation(
        kind = preview.kind,
        fixedValue = preview.fixedGoal,
        finalTarget = preview.finalTarget,
        firstGoal = preview.firstStageGoal,
        reason = reason,
        pace = preview.firstPaceRange,
        intermediateOptions = preview.intermediateOptions,
        defaultIntermediate = preview.defaultIntermediate,
        goalInputRange = preview.goalInputRange,
    )
}

/** 추천 기록으로 004 여정 미리보기를 다시 푼다. 1.6.0 전 추천 기록(여정 종류 없음)이나 지금 규칙으로 풀 수 없으면 null이다. */
internal fun LadderReservation.toPreview(rules: JourneyRules): JourneyPreview? {
    val kind = journeyKind ?: return null
    return try {
        rules.fromFirstStage(kind, recommendedFirstGoal, recommendedPace, ProfileStageTarget.of(axis, goal, null))
    } catch (_: JourneyValidationException) {
        null
    } catch (_: JourneyGoalUnreachableException) {
        null
    }
}

/**
 * 고른 여정 목표를 004 [JourneyRules.selectJourneyGoal]로 검사한다(004 FR-010, 003 FR-024). 후보나 직접 입력 범위 안의
 * 단위에 맞는 값이면 true다. 선택 UI가 없는 여정에는 미리보기 여정 목표만 받는다.
 */
internal fun JourneyRules.acceptsJourneyGoal(
    preview: JourneyPreview,
    journeyGoal: Goal,
): Boolean =
    try {
        selectJourneyGoal(preview, journeyGoal)
        true
    } catch (_: JourneyValidationException) {
        false
    } catch (_: JourneyGoalUnreachableException) {
        false
    }

/** 바뀐 예약 행과(있으면) 새 측정 결과를 Room에 쓰고 foundation 변경 하나로 outbox에 넣는다. 바깥 트랜잭션 안에서 부른다. */
internal suspend fun saveFoundationRows(
    db: LearnRunDatabase,
    outbox: OutboxWriter,
    userId: Id,
    entityId: Id,
    rows: List<LadderReservation>,
    measurement: MeasurementResult? = null,
) {
    measurement?.let { db.stageDao().upsertMeasurements(listOf(it.toEntity())) }
    db.stageDao().upsertReservations(rows.map { it.toEntity() })
    outbox.foundation(db, userId, entityId, measurements = listOfNotNull(measurement), ladderReservations = rows)
}
