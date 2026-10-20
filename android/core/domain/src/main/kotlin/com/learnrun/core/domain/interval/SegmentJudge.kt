package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import java.time.Instant

/** 구간 하나의 판정 결과(data-model 3절). 001 [Interval]의 실제 필드에 그대로 들어간다. */
data class SegmentJudgement(
    // 일시정지·APP_GAP을 뺀 구간 이동 시간.
    val movingMs: Long,
    // 이동 시간에서 SIGNAL_LOST·STOPPED_EXCLUDED 시간을 뺀 판정 시간.
    val judgedMs: Long,
    val inRangeTimeRatio: Double?,
    val inHeartRateRangeRatio: Double?,
    val excluded: Boolean,
    val excludedReason: ExcludedReason?,
) {
    /** [interval]의 실제 판정 필드만 바꾼 값. 시각·이동 시간·평균 페이스는 정책이 채운다. */
    fun applyTo(interval: Interval): Interval =
        interval.copy(
            inRangeTimeRatio = inRangeTimeRatio,
            inHeartRateRangeRatio = inHeartRateRangeRatio,
            excluded = excluded,
            excludedReason = excludedReason,
        )

    companion object {
        /** 시작하지 않은(PLANNED) 구간. */
        val NOT_STARTED = SegmentJudgement(0, 0, null, null, excluded = false, excludedReason = null)
    }
}

/**
 * 구간 안 매초를 목표 페이스·심박 범위로 판정한다(FR-014·017·018, research 5·6절).
 *
 * - 구간은 [Interval.startedAt]부터 [Interval.endedAt] 전까지 1초 단위로 본다. 그 밖의 초(쿨다운 뒤 포함)는 어느 구간에도 들어가지 않는다(FR-029).
 * - 이동 초는 벽시계 초에서 일시정지·APP_GAP 초를 뺀 값이다(001 TrackSegment: APP_GAP은 이동 시간에 넣지 않는다).
 *   판정 초는 이동 초에서 SIGNAL_LOST·STOPPED_EXCLUDED 초를 뺀 값이다.
 * - 빠른 구간은 [Interval.targetPace] 안, 회복 구간은 스테이지 범위 빠른 쪽보다 느리거나 같은 초가 달성이다.
 *   페이스가 없는 초는 빠른 구간에선 미달, 회복 구간에선 달성(멈춤·걷기)으로 본다.
 * - UNFINISHED, 이동 초 0, 판정 초가 이동 초의 [IntervalRuleConfig.minJudgedRatio] 미만이면 구간 전체를 뺀다.
 *   사유는 실제로 제외를 일으킨 사유다. UNFINISHED는 항상 UNFINISHED, 이동 초 0은 PAUSED·APP_GAP 중,
 *   판정 초 부족은 SIGNAL_LOST·STOPPED_EXCLUDED 중에서 [ExcludedReason] 선언 순서의 첫 번째를 남긴다.
 *
 * 013 심박 보충 뒤 재계산은 [heartRateRatio]를 그대로 쓴다.
 */
object SegmentJudge {
    /**
     * [paceSeconds]는 초당 하나를 기대한다. 같은 초(구간 시작 기준 1초 단위)에 값이 여러 개면 목록에서 마지막 값을 쓴다.
     * 006 샘플이 겹칠 수 있어 막지 않는다.
     */
    fun judge(
        interval: Interval,
        status: SegmentStatus,
        stageTargetPace: PaceRange,
        paceSeconds: List<PaceSecond>,
        tracking: Tracking,
        config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
    ): SegmentJudgement {
        val start = interval.startedAt ?: return SegmentJudgement.NOT_STARTED
        val end = interval.endedAt ?: start
        val timeline = Timeline.of(start, end, tracking)
        val work = interval.kind == SegmentKind.FAST || interval.kind == SegmentKind.RECOVERY
        if (!work) {
            return SegmentJudgement(timeline.movingMs, timeline.movingMs, null, null, excluded = false, excludedReason = null)
        }

        val paces =
            paceSeconds
                .filter { !it.at.isBefore(start) && it.at.isBefore(end) }
                .associate { secondOf(start, it.at) to it.paceSecPerKm }
        val reducing = mutableSetOf<ExcludedReason>()
        var judged = 0
        var inRange = 0
        timeline.movingSeconds.forEach { second ->
            val reason = timeline.reducingReasonAt(second)
            if (reason != null) {
                reducing += reason
            } else {
                judged++
                if (achieved(interval, stageTargetPace, paces[second])) inRange++
            }
        }

        val unfinished = status == SegmentStatus.UNFINISHED
        val moving = timeline.movingSeconds.size
        // 50% 하한의 분모는 이동 초다. 구간은 엔진 이동 시간이 계획 길이에 닿아야 끝나므로
        // 일시정지·앱 공백이 끼어도 DONE 구간의 이동 초는 계획 길이만큼 찬다.
        val tooFewJudged = judged == 0 || judged < moving * config.minJudgedRatio
        val reason =
            when {
                unfinished -> ExcludedReason.UNFINISHED
                moving == 0 -> timeline.notMoving.minOrNull()
                tooFewJudged -> reducing.minOrNull()
                else -> null
            }
        val excluded = unfinished || moving == 0 || tooFewJudged
        val heartRate = if (unfinished) null else heartRateRatio(interval, tracking, config)
        return SegmentJudgement(
            movingMs = timeline.movingMs,
            judgedMs = judged * SECOND_MS,
            inRangeTimeRatio = if (excluded) null else inRange.toDouble() / judged,
            inHeartRateRangeRatio = heartRate,
            excluded = excluded,
            excludedReason = reason,
        )
    }

    /**
     * 목표 심박 범위에 머문 비율. 신뢰 샘플을 다음 샘플까지 최대 [IntervalRuleConfig.heartRateHoldMs] 유지한 시간 가중이고,
     * 분모는 페이스 판정 초가 아니라 구간 이동 시간이다. 심박이 이동 시간의 [IntervalRuleConfig.minHeartRateCoverageRatio] 미만을
     * 덮거나 목표 심박·심박 샘플이 없으면 null이다.
     */
    fun heartRateRatio(
        interval: Interval,
        tracking: Tracking,
        config: IntervalRuleConfig = IntervalRuleConfig.DEFAULT,
    ): Double? {
        val min = interval.targetHeartRateMin ?: return null
        val max = interval.targetHeartRateMax ?: return null
        val start = interval.startedAt ?: return null
        val end = interval.endedAt ?: return null
        val moving = Timeline.of(start, end, tracking).movingSeconds
        if (moving.isEmpty()) return null
        val samples = tracking.heartRateSamples?.sortedBy { it.at } ?: return null

        // 구간 시작 시각 이하의 마지막 샘플부터 초 순서대로 한 칸씩 나아간다. 구간 밖 샘플은 훑지 않는다.
        var last = lastIndexAtOrBefore(samples, start)
        var covered = 0
        var inRange = 0
        moving.forEach { second ->
            val at = start.plusMillis(second * SECOND_MS)
            while (last + 1 < samples.size && !samples[last + 1].at.isAfter(at)) last++
            val bpm = heldBpm(samples, last, at, config.heartRateHoldMs) ?: return@forEach
            covered++
            if (bpm in min..max) inRange++
        }
        if (covered < moving.size * config.minHeartRateCoverageRatio) return null
        return inRange.toDouble() / moving.size
    }

    // 시각이 [at] 이하인 마지막 샘플 위치. 없으면 -1.
    private fun lastIndexAtOrBefore(
        sorted: List<HeartRateSample>,
        at: Instant,
    ): Int {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid].at.isAfter(at)) high = mid else low = mid + 1
        }
        return low - 1
    }

    // [at]에 유지 중인 신뢰 심박. [i]는 시각이 [at] 이하인 마지막 샘플 위치다.
    // 그 샘플이 신뢰가 아니거나 유지 시간이 지났으면 null.
    private fun heldBpm(
        sorted: List<HeartRateSample>,
        i: Int,
        at: Instant,
        holdMs: Long,
    ): Int? {
        if (i < 0) return null
        val sample = sorted[i]
        if (!sample.trusted) return null
        val holdEnd = sample.at.plusMillis(holdMs)
        val next = sorted.getOrNull(i + 1)?.at
        val until = if (next != null && next.isBefore(holdEnd)) next else holdEnd
        return if (at.isBefore(until)) sample.bpm else null
    }

    private fun achieved(
        interval: Interval,
        stageTargetPace: PaceRange,
        pace: Double?,
    ): Boolean =
        when (interval.kind) {
            SegmentKind.FAST -> {
                val target = interval.targetPace
                pace != null && target != null && pace in target.fastSecPerKm..target.slowSecPerKm
            }

            SegmentKind.RECOVERY -> {
                pace == null || pace >= stageTargetPace.fastSecPerKm
            }

            else -> {
                false
            }
        }

    private fun secondOf(
        start: Instant,
        at: Instant,
    ): Int = ((at.toEpochMilli() - start.toEpochMilli()) / SECOND_MS).toInt()

    // 구간 안 초별 상태. 초 k는 start + k초 시각으로 판단한다.
    private class Timeline(
        private val start: Instant,
        // 일시정지·APP_GAP이 아닌 초.
        val movingSeconds: List<Int>,
        // 이동 초에서 빠진 초의 사유(PAUSED·APP_GAP).
        val notMoving: Set<ExcludedReason>,
        private val reducing: List<Pair<ExcludedReason, ClosedOpen>>,
    ) {
        val movingMs: Long get() = movingSeconds.size * SECOND_MS

        /** 판정 초에서 빼는 사유(SIGNAL_LOST·STOPPED_EXCLUDED). 겹치면 선언 순서의 첫 번째. */
        fun reducingReasonAt(second: Int): ExcludedReason? {
            val at = start.plusMillis(second * SECOND_MS)
            return reducing.filter { (_, span) -> span.contains(at) }.minOfOrNull { it.first }
        }

        companion object {
            fun of(
                start: Instant,
                end: Instant,
                tracking: Tracking,
            ): Timeline {
                val pauses = tracking.pauses.map { ClosedOpen(it.startedAt, it.endedAt ?: end) }
                val spans =
                    tracking.segments.mapNotNull { segment ->
                        val reason = EXCLUDING[segment.kind] ?: return@mapNotNull null
                        reason to ClosedOpen(segment.startedAt, segment.endedAt ?: end)
                    }
                val appGaps = spans.filter { it.first == ExcludedReason.APP_GAP }.map { it.second }
                val totalSeconds = ((end.toEpochMilli() - start.toEpochMilli() + SECOND_MS - 1) / SECOND_MS).toInt().coerceAtLeast(0)
                val notMoving = mutableSetOf<ExcludedReason>()
                val moving =
                    (0 until totalSeconds).filter { k ->
                        val at = start.plusMillis(k * SECOND_MS)
                        when {
                            pauses.any { it.contains(at) } -> notMoving += ExcludedReason.PAUSED
                            appGaps.any { it.contains(at) } -> notMoving += ExcludedReason.APP_GAP
                            else -> return@filter true
                        }
                        false
                    }
                return Timeline(start, moving, notMoving, spans.filter { it.first != ExcludedReason.APP_GAP })
            }
        }
    }

    private data class ClosedOpen(
        val from: Instant,
        val to: Instant,
    ) {
        fun contains(at: Instant): Boolean = !at.isBefore(from) && at.isBefore(to)
    }

    private val EXCLUDING =
        mapOf(
            TrackSegmentKind.SIGNAL_LOST to ExcludedReason.SIGNAL_LOST,
            TrackSegmentKind.STOPPED_EXCLUDED to ExcludedReason.STOPPED_EXCLUDED,
            TrackSegmentKind.APP_GAP to ExcludedReason.APP_GAP,
        )

    private const val SECOND_MS = 1_000L
}
