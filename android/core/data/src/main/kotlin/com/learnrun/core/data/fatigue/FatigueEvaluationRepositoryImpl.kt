package com.learnrun.core.data.fatigue

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatigueEvaluationRepository
import com.learnrun.core.domain.fatigue.StoredFatigue
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/** 001 run 저장소 위의 008 판정 요약 저장소. 008 전용 Room 표를 만들지 않고 tracking 영역의 1.1.0 필드를 쓴다. */
class FatigueEvaluationRepositoryImpl
    @Inject
    constructor(
        private val runs: RunRepository,
    ) : FatigueEvaluationRepository {
        override suspend fun load(runId: RunId): DomainResult<StoredFatigue> {
            val run =
                runs.observe(runId).first()
                    ?: return DomainResult.Failure(DomainError.Conflict(FatigueEvaluationRepository.RUN_NOT_FOUND))
            return DomainResult.Success(StoredFatigue(run.tracking.fatigueSignals, run.tracking.fatigueEvaluation))
        }

        override suspend fun saveFinal(
            runId: RunId,
            signals: List<FatigueSignal>,
            evaluation: FatigueEvaluation,
        ): DomainResult<Unit> = runs.supplementTracking(runId, TrackingSupplement.Fatigue(signals, evaluation))
    }
