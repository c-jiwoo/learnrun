package com.learnrun.feature.interval

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.IntervalRuleConfig
import com.learnrun.core.domain.interval.SegmentJudge
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * 구간 심박 비율 갱신을 tracking 영역에 쓰는 출구. [intervals]는 `inHeartRateRangeRatio`만 바뀐 전체 목록이다.
 * 실제 저장은 [RepositoryIntervalHeartRateWriter]가 001 심박 보충 묶음으로 한다.
 */
fun interface IntervalHeartRateWriter {
    suspend fun write(
        runId: RunId,
        intervals: List<Interval>,
    ): DomainResult<Unit>
}

/**
 * 001 `RunRepository.supplementTracking`의 심박 보충 묶음(`TrackingSupplement.HeartRate`)으로 구간 목록을 저장한다.
 * 종료 뒤 tracking은 보충 묶음으로만 바꿀 수 있고, 이 묶음은 구간의 심박 범위 비율만 바뀐 변경을 받는다.
 * 심박 표본은 지금 저장된 값을 그대로 넘긴다. 그 사이 표본이 바뀌어도 013이 다시 알려 주면 새 표본으로 다시 계산한다.
 */
class RepositoryIntervalHeartRateWriter(
    private val runs: RunRepository,
) : IntervalHeartRateWriter {
    override suspend fun write(
        runId: RunId,
        intervals: List<Interval>,
    ): DomainResult<Unit> {
        val run =
            runs.observe(runId).first() ?: return DomainResult.Failure(DomainError.Conflict(IntervalHeartRateRecalculator.RUN_NOT_FOUND))
        val samples = run.tracking.heartRateSamples.orEmpty()
        return runs.supplementTracking(runId, TrackingSupplement.HeartRate(samples, intervals = intervals))
    }
}

/**
 * 013이 끊긴 심박을 채운 뒤 구간별 `inHeartRateRangeRatio`만 다시 계산한다(FR-021, research 13절, contracts/interval-result.md).
 * 심박은 참고값이라 `inRangeTimeRatio`·평균·`completed`·`passed`는 건드리지 않는다. 계산은 종료 판정과 같은 [SegmentJudge.heartRateRatio]다.
 * 013이 [recalculate]를 직접 부르거나, [watch]가 `RunRepository.observe`의 `heartRateSamples` 변화를 보고 부른다.
 */
class IntervalHeartRateRecalculator(
    private val runs: RunRepository,
    private val writer: IntervalHeartRateWriter,
    private val config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
    // watch에서 쓰기에 실패했을 때 처음 시도를 포함한 최대 시도 횟수와 시도 사이 간격.
    private val maxAttempts: Int = MAX_ATTEMPTS,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts는 1 이상이어야 한다: $maxAttempts" }
        require(retryDelayMs >= 0) { "retryDelayMs는 0 이상이어야 한다: $retryDelayMs" }
    }

    /** 지금 저장된 심박으로 다시 계산한다. 바뀐 구간이 없거나 대상이 아니면 쓰지 않고 Success(false)다. */
    suspend fun recalculate(runId: RunId): DomainResult<Boolean> {
        val run = runs.observe(runId).first() ?: return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
        return recalculate(run)
    }

    /**
     * [runId]의 `heartRateSamples`가 바뀔 때마다 다시 계산하고 그 결과를 내보낸다. 구독한 쪽 scope가 끝날 때까지 돈다.
     * Failure면 [retryDelayMs] 뒤 최신 기록으로 다시 계산해 최대 [maxAttempts]번까지 시도하고 마지막 결과를 내보낸다.
     * 성공한 심박은 다시 계산하지 않고, 같은 심박이라도 실패한 경우에만 다시 시도한다.
     */
    fun watch(runId: RunId): Flow<DomainResult<Boolean>> =
        runs
            .observe(runId)
            .filterNotNull()
            .filter { !it.inProgress }
            .distinctUntilChangedBy { it.tracking.heartRateSamples }
            .map { run -> withRetry(run) }

    /** 013 보충 알림을 받았을 때 부른다. [watch]와 같은 규칙으로 실패하면 다시 시도한다. */
    suspend fun recalculateWithRetry(runId: RunId): DomainResult<Boolean> {
        val run = runs.observe(runId).first() ?: return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
        return withRetry(run)
    }

    private suspend fun withRetry(run: RunRecord): DomainResult<Boolean> {
        var result = recalculate(run)
        repeat(maxAttempts - 1) {
            if (result !is DomainResult.Failure) return result
            delay(retryDelayMs)
            result = recalculate(run.id)
        }
        return result
    }

    private suspend fun recalculate(run: RunRecord): DomainResult<Boolean> {
        // 진행 중 기록은 종료 판정(IntervalPolicy.finalize)이 계산한다.
        if (run.inProgress) return DomainResult.Success(false)
        val updated = recalculated(run.tracking, config) ?: return DomainResult.Success(false)
        return when (val written = writer.write(run.id, updated)) {
            is DomainResult.Success -> DomainResult.Success(true)
            is DomainResult.Failure -> written
        }
    }

    companion object {
        const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
        const val MAX_ATTEMPTS = 3
        const val RETRY_DELAY_MS = 2_000L

        /**
         * [tracking]의 심박으로 빠른·회복 구간 심박 비율을 다시 계산한 구간 목록. 바뀐 구간이 없거나 인터벌 기록이 아니면 null이다.
         * 시작하지 않은 구간과 목표 심박이 없는 구간(휴대폰만)은 그대로 둔다.
         */
        fun recalculated(
            tracking: Tracking,
            config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
        ): List<Interval>? {
            val intervals = tracking.intervals ?: return null
            if (tracking.intervalSummary == null || tracking.heartRateSamples == null) return null
            val updated =
                intervals.map { interval ->
                    if (!interval.heartRateJudged()) {
                        interval
                    } else {
                        interval.copy(inHeartRateRangeRatio = SegmentJudge.heartRateRatio(interval, tracking, config))
                    }
                }
            return updated.takeIf { it != intervals }
        }

        private fun Interval.heartRateJudged(): Boolean =
            (kind == SegmentKind.FAST || kind == SegmentKind.RECOVERY) &&
                startedAt != null &&
                endedAt != null &&
                targetHeartRateMin != null
    }
}
