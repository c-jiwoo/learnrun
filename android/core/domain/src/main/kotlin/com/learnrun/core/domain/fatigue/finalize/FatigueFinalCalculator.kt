package com.learnrun.core.domain.fatigue.finalize

import com.learnrun.core.domain.fatigue.FatigueContext
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.LiveRunFrame
import com.learnrun.core.domain.fatigue.MinuteMetric
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.fatigue.detect.OverloadDetector
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.fatigue.window.MinuteMetricWindows
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.HrLimitSource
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
 *   판정하지 않은 것으로 남긴다. 그래도 달리는 중 이미 열린(안내했을 수 있는) 신호는 지우지 않고 닫아서 남긴다(data-model 3절).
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
        val windows = MinuteMetricWindows(rules = rules).let { metrics -> frames.flatMap { metrics.add(it) } + metrics.flush() }
        val notEvaluated =
            when {
                run.tracking.movingMs < rules.minEvaluableMovingMs -> FatigueNotEvaluatedReason.TOO_SHORT
                windows.none { it.judgedPaceSecPerKm != null } -> FatigueNotEvaluatedReason.NO_PACE_DATA
                else -> null
            }
        val finalSignals =
            signals.map { signal ->
                val closed = if (signal.endedAt == null) signal.copy(endedAt = maxOf(signal.startedAt, endedAt)) else signal
                closed.copy(evidence = closed.evidence + laterEvidence(closed, frames))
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
        val heartRate = heartRateSummary(run, context, rules)
        val finalEvaluation = heartRate.applyTo(evaluation)
        val drift = driftSignal(run, finalEvaluation, heartRate, context, rules, frames)
        return FatigueFinalResult(finalSignals + listOfNotNull(drift), finalEvaluation)
    }

    /** 013 보충 뒤에는 심박 요약만 바꾼다. 기존 신호·음성·판정 시각은 건드리지 않는다. */
    fun recomputeHeartRate(
        run: RunRecord,
        evaluation: FatigueEvaluation,
        context: FatigueContext,
        rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
    ): FatigueEvaluation = heartRateSummary(run, context, rules).applyTo(evaluation)

    /** 심박 요약과 파생 DRIFT만 다시 계산한다. 실시간 신호와 비심박 판정 값은 보존한다. */
    fun recomputeHeartRateResult(
        run: RunRecord,
        evaluation: FatigueEvaluation,
        context: FatigueContext,
        rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
    ): FatigueFinalResult {
        val heartRate = heartRateSummary(run, context, rules)
        val updated = heartRate.applyTo(evaluation)
        val frames = if (updated.driftDetected == true) RecordFrameSource.frames(run) else emptyList()
        return FatigueFinalResult(listOfNotNull(driftSignal(run, updated, heartRate, context, rules, frames)), updated)
    }

    private fun driftSignal(
        run: RunRecord,
        evaluation: FatigueEvaluation,
        heartRate: HeartRateSummary,
        context: FatigueContext,
        rules: FatigueRuleSet,
        frames: List<LiveRunFrame>,
    ): FatigueSignal? =
        if (evaluation.evaluated && heartRate.drift == true) {
            val half = run.tracking.movingMs / 2
            val at = frames.firstOrNull { it.movingMs >= half }?.at ?: requireNotNull(run.endedAt)
            FatigueSignal(
                id = FatigueEngine.replayId(run.id, FatigueSignalKind.DRIFT, at),
                kind = FatigueSignalKind.DRIFT,
                startedAt = at,
                endedAt = requireNotNull(run.endedAt),
                causes = listOf(FatigueCauses.HR_DRIFT),
                evidence = heartRate.evidence,
                sensitive = context.sensitive,
                spoken = false,
                ruleVersion = rules.version,
            )
        } else {
            null
        }

    private data class HeartRateSummary(
        val limit: Int? = null,
        val source: HrLimitSource? = null,
        val decoupling: Double? = null,
        val drift: Boolean? = null,
        val overloadMs: Long? = null,
        val evidence: Map<String, Double> = emptyMap(),
    ) {
        fun applyTo(e: FatigueEvaluation) =
            e.copy(
                hrLimitBpm = limit,
                hrLimitSource = source,
                // 미판정 기록은 드리프트 결론을 남기지 않는다. 보충 재계산도 같은 규칙을 따른다.
                decouplingPct = decoupling.takeIf { e.evaluated },
                driftDetected = drift.takeIf { e.evaluated },
                // FR-017·FR-028: 측정된 상한 초과 이동 시간은 페이스·최소 길이 판정과 독립적으로 유지한다.
                overloadTotalMs = overloadMs,
            )
    }

    private fun heartRateSummary(
        run: RunRecord,
        context: FatigueContext,
        rules: FatigueRuleSet,
    ): HeartRateSummary {
        // 같은 시각이 여러 출처에 있으면 실시간 표본을 우선해 한 번만 센다.
        val samples =
            run.tracking.heartRateSamples
                .orEmpty()
                .filter { it.trusted }
                .groupBy { it.at }
                .values
                .map { group -> group.minBy { it.source.ordinal }.copy(source = HeartRateSource.WATCH_LIVE) }
        if (samples.isEmpty()) return HeartRateSummary()
        val finalRun = run.copy(tracking = run.tracking.copy(heartRateSamples = samples))
        val frames = RecordFrameSource.frames(finalRun)
        val metrics = MinuteMetricWindows(rules = rules)
        val windows =
            (frames.flatMap { metrics.add(it) } + metrics.flush()).filter {
                it.heartRateBpm != null && it.heartRateSampleCount >= rules.hrMinSamplesPerMinute && it.heartRateGapMs < rules.hrGapMs
            }
        val limit = OverloadDetector.limitBpm(context, rules)
        val overload = windows.filter { it.heartRateBpm!! > limit }.sumOf { it.endMovingMs - it.startMovingMs }
        val half = run.tracking.movingMs / 2

        fun average(
            from: Long,
            to: Long,
        ): Pair<Double, Double>? {
            val usable =
                windows
                    .filter { it.gapPaceSecPerKm != null && it.gapPaceSecPerKm > 0 }
                    .mapNotNull { window ->
                        val weight = (minOf(to, window.endMovingMs) - maxOf(from, window.startMovingMs)).coerceAtLeast(0)
                        if (weight > 0) window to weight.toDouble() else null
                    }
            val duration = usable.sumOf { it.second }
            if (duration == 0.0) return null
            return usable.sumOf { (w, ms) -> w.heartRateBpm!! * ms } / duration to
                usable.sumOf { (w, ms) -> 1000.0 / w.gapPaceSecPerKm!! * ms } / duration
        }
        val first = average(0, half)
        val second = average(half, run.tracking.movingMs)
        val source = if (context.birthYear == null) HrLimitSource.DEFAULT else HrLimitSource.BIRTH_YEAR
        if (first == null || second == null || first.first <= 0 || first.second <= 0 || second.second <= 0) {
            return HeartRateSummary(limit = limit, source = source, overloadMs = overload)
        }
        val firstRatio = first.first / first.second
        val secondRatio = second.first / second.second
        val decoupling = (secondRatio / firstRatio - 1) * 100
        val paceDiff = kotlin.math.abs(first.second / second.second - 1) * 100
        val hrRise = (second.first / first.first - 1) * 100
        return HeartRateSummary(
            limit,
            source,
            decoupling,
            paceDiff <= rules.driftSimilarPaceRatio * 100 + 1e-9 && hrRise >= rules.driftHrRiseRatio * 100 - 1e-9,
            overload,
            mapOf(
                "firstHalfHrPerSpeed" to firstRatio,
                "secondHalfHrPerSpeed" to secondRatio,
                "decouplingPct" to decoupling,
                "paceDiffPct" to paceDiff,
                "hrRisePct" to hrRise,
            ),
        )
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
