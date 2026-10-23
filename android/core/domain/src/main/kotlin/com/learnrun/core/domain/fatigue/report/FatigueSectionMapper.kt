package com.learnrun.core.domain.fatigue.report

import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

/** 저장된 판정과 근거만 표시 값으로 바꾼다. 신호를 다시 판정하지 않는다. */
object FatigueSectionMapper {
    fun map(
        run: RunRecord,
        evaluation: FatigueEvaluation?,
    ): FatigueSectionModel = mapTracking(run.tracking, evaluation, run.startedAt)

    /** 009 종료 판정 port는 Tracking만 받으므로 같은 시작 시각을 종료·경과 시간으로 되살린다. */
    fun improvementHint(
        tracking: Tracking,
        evaluation: FatigueEvaluation?,
    ): ImprovementHint? {
        val ended = tracking.endedAt ?: return null
        return mapTracking(tracking, evaluation, ended.minusMillis(tracking.elapsedMs)).improvementHint
    }

    private fun mapTracking(
        tracking: Tracking,
        evaluation: FatigueEvaluation?,
        startedAt: Instant,
    ): FatigueSectionModel {
        val version = evaluation?.ruleVersion ?: tracking.fatigueSignals.firstOrNull()?.ruleVersion ?: FatigueRuleSet.DEFAULT.version
        if (evaluation == null) return FatigueSectionModel(FatigueSectionState.PENDING, ruleVersion = version)
        if (!evaluation.evaluated) {
            val key =
                when (evaluation.notEvaluatedReason) {
                    FatigueNotEvaluatedReason.NO_PACE_DATA -> FatiguePhrases.NO_PACE_DATA
                    else -> FatiguePhrases.TOO_SHORT
                }
            return FatigueSectionModel(
                FatigueSectionState.NOT_EVALUATED,
                notEvaluatedText = FatiguePhrases.screen(key),
                ruleVersion = version,
            )
        }
        val first =
            tracking.fatigueSignals.filter { it.kind == FatigueSignalKind.FATIGUE }.minWithOrNull(SIGNAL_ORDER)
                ?: tracking.fatigueSignals.filter { it.kind == FatigueSignalKind.OVERLOAD }.minWithOrNull(SIGNAL_ORDER)
        val line = first?.let { signalLine(it, movingMinute(tracking, startedAt, it.startedAt)) }
        val hint =
            if (first?.kind == FatigueSignalKind.FATIGUE && line != null) {
                ImprovementHint(line.startedMinute, primaryCause(first), line.text.substringBefore("("), line.numbers)
            } else {
                null
            }
        val heart =
            if (tracking.heartRateSamples.isNullOrEmpty()) {
                null
            } else {
                val key =
                    when {
                        evaluation.driftDetected == true || (evaluation.overloadTotalMs ?: 0) > 0 -> FatiguePhrases.HEART_RATE_RAISED
                        evaluation.driftDetected == false -> FatiguePhrases.HEART_RATE_STABLE
                        else -> FatiguePhrases.HEART_RATE_UNKNOWN
                    }
                HeartRateLine(evaluation.decouplingPct, evaluation.overloadTotalMs ?: 0, FatiguePhrases.screen(key))
            }
        return FatigueSectionModel(
            state = if (line == null) FatigueSectionState.NO_SIGNAL else FatigueSectionState.HAS_SIGNAL,
            noSignalText = if (line == null) FatiguePhrases.screen(FatiguePhrases.NO_SIGNAL) else null,
            firstSignal = line,
            heartRate = heart,
            improvementHint = hint,
            ruleVersion = version,
        )
    }

    private fun primaryCause(signal: FatigueSignal): String =
        FatigueCauses.ORDER.firstOrNull { it in signal.causes } ?: signal.causes.firstOrNull().orEmpty()

    private fun signalLine(
        signal: FatigueSignal,
        minute: Int,
    ): FirstSignalLine {
        val numbers = signal.evidence.filterValues { it.isFinite() }.toMap()
        val cause = primaryCause(signal)
        val key =
            when (cause) {
                FatigueCauses.CADENCE_DROP -> FatiguePhrases.SECTION_CADENCE
                FatigueCauses.PACE_SLOWDOWN -> FatiguePhrases.SECTION_PACE
                FatigueCauses.PACE_UNSTABLE -> FatiguePhrases.SECTION_UNSTABLE
                FatigueCauses.HR_OVER_LIMIT -> FatiguePhrases.SECTION_OVERLOAD
                else -> FatiguePhrases.SECTION_GENERIC
            }
        val pair =
            when (cause) {
                FatigueCauses.CADENCE_DROP -> "baselineCadenceSpm" to "laterCadenceSpm"
                FatigueCauses.PACE_SLOWDOWN -> "baselineGapPaceSecPerKm" to "laterGapPaceSecPerKm"
                else -> null
            }
        var text = FatiguePhrases.screen(key).replace("{m}", minute.toString())
        if (pair != null) {
            val b = numbers[pair.first]?.takeIf { it >= 0 && it < Int.MAX_VALUE }
            val l = numbers[pair.second]?.takeIf { it >= 0 && it < Int.MAX_VALUE }
            text =
                if (b == null || l == null) {
                    text.substringBefore("(")
                } else {
                    fun display(value: Double): String {
                        val rounded = value.roundToInt()
                        return if (cause == FatigueCauses.PACE_SLOWDOWN) {
                            "${rounded / 60}:${(rounded % 60).toString().padStart(2, '0')}"
                        } else {
                            rounded.toString()
                        }
                    }
                    text.replace("{b}", display(b)).replace("{l}", display(l))
                }
        }
        return FirstSignalLine(minute, signal.causes.toList(), text, numbers)
    }

    // 표본을 재생하지 않고 저장된 제외 구간의 합집합만 뺀다. 겹친 정지·일시정지를 두 번 빼지 않는다.
    private fun movingMinute(
        tracking: Tracking,
        startedAt: Instant,
        signalAt: Instant,
    ): Int {
        val at = maxOf(startedAt, minOf(signalAt, tracking.endedAt ?: signalAt))
        val ranges =
            (
                tracking.pauses.map { it.startedAt to (it.endedAt ?: at) } +
                    tracking.segments.filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }.map { it.startedAt to (it.endedAt ?: at) }
            ).map { maxOf(startedAt, it.first) to minOf(at, it.second) }
                .filter { it.second.isAfter(it.first) }
                .sortedBy { it.first }
        var excluded = 0L
        var through = startedAt
        for ((from, to) in ranges) {
            val begin = maxOf(from, through)
            if (to.isAfter(begin)) excluded += Duration.between(begin, to).toMillis()
            through = maxOf(through, to)
        }
        return ((Duration.between(startedAt, at).toMillis() - excluded).coerceAtLeast(0) / 60_000).toInt()
    }

    private val SIGNAL_ORDER = compareBy<FatigueSignal>({ it.startedAt }, { it.id.toString() })
}
