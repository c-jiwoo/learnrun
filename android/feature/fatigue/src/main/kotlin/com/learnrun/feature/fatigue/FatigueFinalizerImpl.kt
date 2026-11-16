package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.FatigueEvaluationRepository
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.port.RunRepository
import kotlinx.coroutines.flow.first
import javax.inject.Inject

/**
 * 008 종료 처리(contracts/live-coaching.md "009 → 008: 마감"). 009 `FinalizeRunResultUseCase`가 DEM GAP 확정 뒤 한 번 부른다.
 *
 * - 이미 판정 요약이 있으면 다시 쓰지 않고 그 값을 돌려준다. 001은 `TrackingSupplement.Fatigue`를 종료 뒤 한 번만 받는다.
 * - 휴대폰 기록은 저장된 신호를 유지하고, 예전 "워치만" 기록(이전 기록 읽기용)은 재생해서 신호를 만든다.
 * - [FatigueFinalCalculator]로 닫기·후반 값·심박 요약·드리프트·미판정 사유를 확정한다.
 */
class FatigueFinalizerImpl
    @Inject
    constructor(
        private val runs: RunRepository,
        private val evaluations: FatigueEvaluationRepository,
        private val contexts: FatigueContextLoader,
        private val clock: Clock,
    ) : FatigueFinalizer {
        private val rules = FatigueRuleSet.DEFAULT

        override suspend fun finish(runId: RunId): DomainResult<FatigueEvaluation> {
            val stored =
                when (val loaded = evaluations.load(runId)) {
                    is DomainResult.Failure -> return loaded
                    is DomainResult.Success -> loaded.value
                }
            stored.evaluation?.let { return DomainResult.Success(it) }
            val run =
                runs.observe(runId).first()
                    ?: return DomainResult.Failure(DomainError.Conflict(FatigueEvaluationRepository.RUN_NOT_FOUND))
            if (run.inProgress) return validationFailure(ValidationCodes.REQUIRED, "endedAt")
            val context =
                when (val loaded = contexts.load(runId)) {
                    is DomainResult.Failure -> return loaded
                    is DomainResult.Success -> loaded.value
                }
            val signals = if (run.mode == RunMode.WATCH) FatigueEngine.replay(run, context, rules = rules).signals else stored.signals
            val result = FatigueFinalCalculator.calculate(run, signals, context, clock.now(), rules)
            return when (val saved = evaluations.saveFinal(runId, result.signals, result.evaluation)) {
                is DomainResult.Success -> {
                    DomainResult.Success(result.evaluation)
                }

                // 다른 호출이 먼저 썼으면 그 값을 돌려준다.
                is DomainResult.Failure -> {
                    evaluations.load(runId).let { reloaded ->
                        (reloaded as? DomainResult.Success)?.value?.evaluation?.let { DomainResult.Success(it) } ?: saved
                    }
                }
            }
        }
    }
