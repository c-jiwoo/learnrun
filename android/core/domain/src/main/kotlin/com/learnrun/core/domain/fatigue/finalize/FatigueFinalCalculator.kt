package com.learnrun.core.domain.fatigue.finalize

import com.learnrun.core.domain.fatigue.FatigueContext
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.LiveRunFrame
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.fatigue.window.MinuteMetricWindows
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunRecord
import java.time.Instant

/** 종료 계산 결과. [signals]와 [evaluation]을 001 `TrackingSupplement.Fatigue` 한 묶음으로 쓴다. */
data class FatigueFinalResult(
    val signals: List<FatigueSignal>,
    val evaluation: FatigueEvaluation,
)

/**
 * 종료 계산(data-model 1·3절). 저장된 신호를 다시 판정하지 않고 아래만 한다.
 *
 * - 열린 신호를 `run.endedAt`으로 닫는다.
 * - 신호 구간(startedAt~endedAt)의 이동 시간 평균으로 `laterCadenceSpm`·`laterGapPaceSecPerKm`를 채운다.
 * - 이동 시간이 [FatigueRuleSet.minEvaluableMovingMs] 미만이면 `TOO_SHORT`, 페이스가 있는 1분 창이 없으면 `NO_PACE_DATA`로
 *   판정하지 않은 것으로 남기고 신호는 비운다.
 */
object FatigueFinalCalculator {
    fun calculate(
        run: RunRecord,
        signals: List<FatigueSignal>,
        context: FatigueContext,
        evaluatedAt: Instant,
        rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
    ): FatigueFinalResult {
        val endedAt = requireNotNull(run.endedAt) { "종료된 run만 계산한다" }
        val frames = RecordFrameSource.frames(run)
        val windows = MinuteMetricWindows().let { metrics -> frames.flatMap { metrics.add(it) } + metrics.flush() }
        val notEvaluated =
            when {
                run.tracking.movingMs < rules.minEvaluableMovingMs -> FatigueNotEvaluatedReason.TOO_SHORT
                windows.none { it.judgedPaceSecPerKm != null } -> FatigueNotEvaluatedReason.NO_PACE_DATA
                else -> null
            }
        val finalSignals =
            if (notEvaluated != null) {
                emptyList()
            } else {
                signals.map { signal ->
                    val closed = if (signal.endedAt == null) signal.copy(endedAt = maxOf(signal.startedAt, endedAt)) else signal
                    closed.copy(evidence = closed.evidence + laterEvidence(closed, frames))
                }
            }
        val evaluation =
            FatigueEvaluation(
                ruleVersion = rules.version,
                evaluated = notEvaluated == null,
                notEvaluatedReason = notEvaluated,
                sensitive = context.sensitive,
                sensitiveReasons = context.sensitiveReasons,
                cadenceAvailable = frames.any { it.cadence.isNotEmpty() },
                gapAvailable = windows.any { it.gapPaceSecPerKm != null },
                hrLimitBpm = null,
                hrLimitSource = null,
                decouplingPct = null,
                driftDetected = null,
                overloadTotalMs = null,
                liveEvaluated = run.mode != RunMode.WATCH,
                evaluatedAt = evaluatedAt,
            )
        return FatigueFinalResult(finalSignals, evaluation)
    }

    // 신호 구간의 달린 프레임으로 후반 값을 낸다. 원인에 해당하는 키만 넣는다.
    private fun laterEvidence(
        signal: FatigueSignal,
        frames: List<LiveRunFrame>,
    ): Map<String, Double> {
        val end = signal.endedAt ?: return emptyMap()
        var previousMoving = 0L
        val running =
            frames.mapNotNull { frame ->
                val moving = frame.movingMs - previousMoving
                previousMoving = frame.movingMs
                val inside = frame.at.isAfter(signal.startedAt) && !frame.at.isAfter(end)
                if (inside && frame.state == FrameState.RUNNING && !frame.dropped) frame to moving else null
            }
        if (running.isEmpty()) return emptyMap()
        return buildMap {
            if (FatigueCauses.CADENCE_DROP in signal.causes) {
                val cadence = running.flatMap { it.first.cadence }
                if (cadence.isNotEmpty()) put("laterCadenceSpm", cadence.map { it.spm }.average())
            }
            if (FatigueCauses.PACE_SLOWDOWN in signal.causes) {
                val gapComplete = running.all { it.first.gapDistanceMeters != null }
                val meters = running.sumOf { (frame, _) -> if (gapComplete) frame.gapDistanceMeters!! else frame.routeDeltaMeters }
                val movingMs = running.sumOf { it.second }
                if (meters > 0) put("laterGapPaceSecPerKm", movingMs / meters)
            }
        }
    }
}
