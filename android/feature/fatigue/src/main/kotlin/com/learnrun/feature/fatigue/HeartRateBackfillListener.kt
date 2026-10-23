package com.learnrun.feature.fatigue

import android.util.Log
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.RunRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HeartRateBackfillListener
    @Inject
    constructor(
        private val notifications: HeartRateBackfillNotifications,
        private val runs: RunRepository,
        private val contexts: FatigueContextLoader,
        @FatigueScope private val scope: CoroutineScope,
    ) {
        private var job: Job? = null

        @Synchronized
        fun install() {
            if (job?.isActive == true) return
            job =
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    notifications.events.collect { runId ->
                        try {
                            val result = recompute(runId)
                            if (result is DomainResult.Failure) Log.w("HeartRateBackfill", "심박 요약 저장 실패: ${result.error}")
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            Log.w("HeartRateBackfill", "심박 요약 재계산 실패", failure)
                        }
                    }
                }
        }

        internal suspend fun recompute(runId: RunId): DomainResult<Unit> {
            repeat(3) {
                val run =
                    runs.observe(runId).first()
                        ?: return DomainResult.Failure(DomainError.Conflict("RUN_NOT_FOUND"))
                // 최종 판정 전 보충은 finish가 최신 심박으로 계산한다.
                val evaluation = run.tracking.fatigueEvaluation ?: return DomainResult.Success(Unit)
                val context =
                    when (val loaded = contexts.load(runId)) {
                        is DomainResult.Failure -> return loaded
                        is DomainResult.Success -> loaded.value
                    }
                val updated = FatigueFinalCalculator.recomputeHeartRate(run, evaluation, context)
                val saved = runs.updateFatigueHeartRate(runId, run.tracking.heartRateSamples.orEmpty(), updated)
                if (saved !is DomainResult.Failure || saved.error != DomainError.Conflict("HR_SAMPLES_CHANGED")) return saved
            }
            return DomainResult.Failure(DomainError.Conflict("HR_SAMPLES_CHANGED"))
        }
    }
