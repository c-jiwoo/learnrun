package com.learnrun.feature.assessment.result

import com.learnrun.core.domain.assessment.model.InvalidAdvice
import com.learnrun.core.domain.assessment.model.InvalidReason

sealed interface AssessmentResultUiState {
    data object Loading : AssessmentResultUiState

    // run이 없거나 측정 run이 아니다.
    data object Missing : AssessmentResultUiState

    /** 유효 측정. 체감 강도를 고르기 전에는 다음으로 넘어가지 않는다(FR-011). */
    data class Valid(
        val sustainedMs: Long,
        val distanceMeters: Double,
        val comfortablePaceSecPerKm: Double?,
        val selectedExertion: Int?,
        val saving: Boolean,
        val problem: ResultProblem? = null,
        val firstMeasurement: Boolean = true,
    ) : AssessmentResultUiState

    /** 무효 측정. 체감 강도를 묻지 않고 이유와 해결 방법, "다시 재기"만 준다(FR-017). [advice]로 연속 무효를 강조한다(FR-021). */
    data class Invalid(
        val reason: InvalidReason?,
        val advice: InvalidAdvice,
        val firstMeasurement: Boolean = true,
        // true면 새 측정이 아니라 현재 결과의 저장을 다시 시도한다. 연속 무효 집계는 저장 성공 뒤에만 쓴다.
        val saveFailed: Boolean = false,
        // 판정에 쓴 쉬지 않고 버틴 시간과 거리(Valid.sustainedMs와 같은 값). 넘기지 않으면 줄을 그리지 않는다(S15P31E104-576).
        val sustainedMs: Long? = null,
        val distanceMeters: Double? = null,
    ) : AssessmentResultUiState
}
