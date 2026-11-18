package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord

/**
 * 체감 강도 저장 port(T050, FR-014~015). 결과 화면과 011 기록 상세가 `UpdatePerceivedExertionUseCase`로 같이 쓴다.
 *
 * 구현은 같은 계정 DB의 한 트랜잭션 안에서 최신 report를 읽고 [PerceivedExertionRule]로 `perceivedExertion`만 바꿔
 * `RunRepository.supplementReport`로 쓴다. `supplementReport`는 report 전체를 넘어온 값으로 바꾸므로, 트랜잭션 밖에서 읽은
 * 스냅샷을 쓰면 그 사이 다른 경로가 바꾼 값을 되돌린다. report 일부만 바꾸는 다른 경로(U3 추천 재계산 등)도 같은 방식으로
 * 트랜잭션 안에서 읽고 쓰면 서로 덮어쓰지 않는다. 구현은 `core/data/report`에 둔다.
 */
fun interface PerceivedExertionWriter {
    suspend fun update(
        runId: RunId,
        level: Int,
    ): DomainResult<Unit>
}

/** 체감 강도 저장 규칙. [PerceivedExertionWriter] 구현이 트랜잭션 안에서 읽은 최신 run에 적용한다. */
object PerceivedExertionRule {
    /** 거뜬해요(1)·괜찮아요(2)·적당해요(3)·힘들어요(4)·한계예요(5). */
    val LEVELS = 1..5

    const val RUN_NOT_FOUND = "RUN_NOT_FOUND"

    /** 이미 고른 체감 강도를 다른 값으로 바꾸려 했다. 한 번 고르면 바꿀 수 없다(009 FR-014, 2026-11-16). */
    const val ALREADY_CHOSEN = "PERCEIVED_EXERTION_ALREADY_CHOSEN"

    private const val FIELD = "perceivedExertion"

    /**
     * [record]의 report에서 체감 강도만 [level]로 바꾼 값. 이미 같은 값이면 저장할 것이 없어 Success(null)다.
     * 비율·통과·실측 기록·칼로리 같은 확정 값은 다시 계산하지 않는다(data-model 1절).
     * 측정 기록은 003이 `MeasurementResult`에 체감 강도를 받으므로 거절하고, 종료 처리가 report를 쓰기 전이면 거절한다.
     * 이미 다른 값을 골랐으면 [ALREADY_CHOSEN]으로 거절한다(2026-11-16).
     */
    fun apply(
        record: RunRecord?,
        level: Int,
    ): DomainResult<Report?> {
        if (level !in LEVELS) return validationFailure(ValidationCodes.OUT_OF_RANGE, FIELD)
        if (record == null) return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
        if (record.kind == RunKind.ASSESSMENT) return validationFailure(ValidationCodes.NOT_ALLOWED, "kind")
        val report = record.report ?: return validationFailure(ValidationCodes.REQUIRED, "report")
        val chosen = report.perceivedExertion
        if (chosen == level) return DomainResult.Success(null)
        if (chosen != null) return DomainResult.Failure(DomainError.Conflict(ALREADY_CHOSEN))
        return DomainResult.Success(report.copy(perceivedExertion = level))
    }
}
