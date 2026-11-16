package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 실력 측정 기록 상세(009 US7)가 읽는 저장값. 003이 저장한 측정 결과와, 그 측정으로 만든 첫 여정·새 여정 추천 기록이다.
 * 다시 계산하지 않고 저장된 값만 옮긴다. 재측정 수준(FR-019)은 저장하지 않아 여기에 없다.
 */
data class AssessmentRecord(
    val measurement: MeasurementResult?,
    val reservation: LadderReservation?,
)

/** run 하나의 [AssessmentRecord]를 관찰한다. 측정 결과가 아직 없으면 두 값 모두 null이다. */
fun interface AssessmentRecordSource {
    fun observe(runId: RunId): Flow<AssessmentRecord>

    companion object {
        val None = AssessmentRecordSource { flowOf(AssessmentRecord(null, null)) }
    }
}
