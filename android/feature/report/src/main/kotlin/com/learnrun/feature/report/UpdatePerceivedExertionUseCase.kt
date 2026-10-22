package com.learnrun.feature.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.PerceivedExertionRule
import com.learnrun.core.domain.report.PerceivedExertionWriter
import javax.inject.Inject

/**
 * 체감 강도 저장(T050, FR-014~015). 결과 화면과 011 기록 상세가 같이 쓴다.
 *
 * 저장은 [PerceivedExertionWriter]가 같은 계정 DB의 한 트랜잭션 안에서 최신 report를 읽어 `perceivedExertion`만 바꿔 쓴다.
 * 그래서 다른 경로가 먼저 바꾼 report 값을 옛 스냅샷으로 덮어쓰지 않는다. 비율·통과·실측 기록·칼로리 같은 확정 값은
 * 다시 계산하지 않는다(data-model 1절). 거절 규칙은 [PerceivedExertionRule]에 있다: 1~5 밖, 측정 기록(003이 `MeasurementResult`에
 * 체감 강도를 받는다), 종료 처리가 report를 쓰기 전, run 없음.
 *
 * 체감 강도를 고른 뒤 추천을 다시 계산하는 일(US2-4)은 결과 화면 `ResultViewModel`이 저장 성공 직후 `ReportUpdateWriter`로 한다.
 */
class UpdatePerceivedExertionUseCase
    @Inject
    constructor(
        private val writer: PerceivedExertionWriter,
    ) {
        suspend operator fun invoke(
            runId: RunId,
            level: Int,
        ): DomainResult<Unit> {
            // 범위 밖 값은 DB를 열지 않고 거절한다. 나머지 규칙은 트랜잭션 안에서 최신 값으로 본다.
            if (level !in LEVELS) return validationFailure(ValidationCodes.OUT_OF_RANGE, FIELD)
            return writer.update(runId, level)
        }

        companion object {
            /** 거뜬해요(1)·괜찮아요(2)·적당해요(3)·힘들어요(4)·한계예요(5). */
            val LEVELS = PerceivedExertionRule.LEVELS

            const val RUN_NOT_FOUND = PerceivedExertionRule.RUN_NOT_FOUND

            private const val FIELD = "perceivedExertion"
        }
    }
