package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal

/** 저장된 피로 신호와 판정 요약. 종료 계산 전이면 [evaluation]이 null이다. */
data class StoredFatigue(
    val signals: List<FatigueSignal>,
    val evaluation: FatigueEvaluation?,
)

/**
 * 008 판정 요약 저장소 port. 001 `Tracking.fatigueEvaluation`을 읽고, 종료 뒤 확정값은 001 `RunRepository.supplementTracking`으로
 * 한 번 쓴다. 008 전용 표는 없다. 구현은 core:data다.
 */
interface FatigueEvaluationRepository {
    /** run이 없으면 Conflict([RUN_NOT_FOUND]). */
    suspend fun load(runId: RunId): DomainResult<StoredFatigue>

    /** 종료된 run에 묶음으로 한 번만 쓴다. 두 번째는 001 Validation(SUPPLEMENT_ALREADY_APPLIED)이다. */
    suspend fun saveFinal(
        runId: RunId,
        signals: List<FatigueSignal>,
        evaluation: FatigueEvaluation,
    ): DomainResult<Unit>

    companion object {
        const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
    }
}
