package com.learnrun.feature.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * 체감 강도 저장(T050, FR-014~015). 결과 화면과 011 기록 상세가 같이 쓴다.
 *
 * 저장된 report에서 `perceivedExertion`만 바꿔 001 `RunRepository.supplementReport`로 다시 쓴다. 비율·통과·실측 기록·칼로리 같은
 * 확정 값은 읽은 그대로 넘겨 다시 계산하지 않는다(data-model 1절). 측정 기록은 003이 `MeasurementResult`에 체감 강도를 받으므로
 * 여기서 쓰지 않고(무효 측정은 항상 null), 종료 처리가 report를 쓰기 전이면 저장하지 않는다.
 *
 * 체감 강도를 고른 뒤 추천을 다시 계산하는 일(US2-4)은 US3 화면 연결이 맡는다.
 */
class UpdatePerceivedExertionUseCase
    @Inject
    constructor(
        private val runs: RunRepository,
    ) {
        suspend operator fun invoke(
            runId: RunId,
            level: Int,
        ): DomainResult<Unit> {
            if (level !in LEVELS) return validationFailure(ValidationCodes.OUT_OF_RANGE, FIELD)
            val record = runs.observe(runId).first() ?: return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
            if (record.kind == RunKind.ASSESSMENT) return validationFailure(ValidationCodes.NOT_ALLOWED, "kind")
            val report = record.report ?: return validationFailure(ValidationCodes.REQUIRED, "report")
            if (report.perceivedExertion == level) return DomainResult.Success(Unit)
            return runs.supplementReport(runId, ReportResult(report.copy(perceivedExertion = level)))
        }

        companion object {
            /** 거뜬해요(1)·괜찮아요(2)·적당해요(3)·힘들어요(4)·한계예요(5). */
            val LEVELS = 1..5

            const val RUN_NOT_FOUND = "RUN_NOT_FOUND"

            private const val FIELD = "perceivedExertion"
        }
    }
