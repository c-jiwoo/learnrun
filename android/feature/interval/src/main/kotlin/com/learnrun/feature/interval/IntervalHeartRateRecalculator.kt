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
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * 구간 심박 비율 갱신을 tracking 영역에 쓰는 출구.
 * 001 `RunRepository.supplementTracking` 보충 묶음은 GAP·FATIGUE 두 개뿐이고 종료 뒤 `appendTracking`은 거절되므로,
 * 001에 심박 보충 묶음이 생기기 전까지 app 모듈이 이 출구를 연결한다. [intervals]는 `inHeartRateRangeRatio`만 바뀐 전체 목록이다.
 */
fun interface IntervalHeartRateWriter {
    suspend fun write(
        runId: RunId,
        intervals: List<Interval>,
    ): DomainResult<Unit>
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
) {
    /** 지금 저장된 심박으로 다시 계산한다. 바뀐 구간이 없거나 대상이 아니면 쓰지 않고 Success(false)다. */
    suspend fun recalculate(runId: RunId): DomainResult<Boolean> {
        val run = runs.observe(runId).first() ?: return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
        return recalculate(run)
    }

    /** [runId]의 `heartRateSamples`가 바뀔 때마다 다시 계산한다. 구독한 쪽 scope가 끝날 때까지 돈다. */
    suspend fun watch(runId: RunId) {
        runs
            .observe(runId)
            .filterNotNull()
            .filter { !it.inProgress }
            .distinctUntilChangedBy { it.tracking.heartRateSamples }
            .collect { recalculate(it) }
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
