package com.learnrun.core.domain.fatigue.input

import com.learnrun.core.domain.fatigue.LiveRunFrame
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.tracking.AltitudeSource
import com.learnrun.core.domain.tracking.ExcludedReason
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.gap.GapPoint
import com.learnrun.core.domain.tracking.gap.LiveGapWindow
import java.time.Duration
import java.time.Instant
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 저장 기록을 1Hz [RunSample]로 되살려 [LiveFrameAssembler]에 넣는다. 달리는 중과 같은 경로라 같은 1Hz 데이터면 같은 프레임이 나온다.
 *
 * - 제외 구간은 001 `pauses`와 `Tracking.segments`(STOPPED_EXCLUDED·SIGNAL_LOST·APP_GAP)에서만 읽고 `Pause.kind`에 다른 뜻을 기대하지 않는다.
 *   APP_GAP은 SIGNAL_LOST로 보고 1분 창을 끊는다.
 * - 거리는 경로 점 사이를 시각으로 보간한다. GAP은 기기 고도로 006 [LiveGapWindow]를 불러 만든다. 고도가 없으면 null이다.
 * - 심박은 WATCH_LIVE만 전달한다. 평균에는 trusted만 쓰고, 나머지는 안전 안내 조건의 비율 계산에만 쓴다.
 * - 케이던스 출처는 006과 같게 출발 모드로 정한다([cadenceSourceOf]).
 * - 초는 늘 앞으로만 가므로 경로 점과 제외 구간을 커서로 따라가며 한 번씩만 훑는다.
 */
object RecordFrameSource {
    private const val SECOND_MS = 1_000L
    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun frames(
        run: RunRecord,
        samplesPerFrame: Int = LiveFrameAssembler.DEFAULT_SAMPLES_PER_FRAME,
    ): List<LiveRunFrame> {
        val assembler = LiveFrameAssembler(samplesPerFrame, cadenceSourceOf(run.mode))
        val frames = samples(run).mapNotNull { assembler.add(it) }
        return frames + listOfNotNull(assembler.flush())
    }

    /** 006 `CadenceTracker`와 같은 규칙. 출처는 출발 때 모드로 정하고 달리는 중 바꾸지 않는다. */
    fun cadenceSourceOf(mode: RunMode): CadenceSource =
        when (mode) {
            RunMode.PHONE -> CadenceSource.PHONE
            RunMode.PHONE_WATCH, RunMode.WATCH -> CadenceSource.WATCH
        }

    /** 출발 1초 뒤부터 종료 시각까지 1초마다 샘플 하나. 각 샘플은 그 시각에 끝나는 1초를 나타낸다. */
    fun samples(run: RunRecord): List<RunSample> {
        val tracking = run.tracking
        val start = run.startedAt
        val end = tracking.endedAt ?: tracking.routePoints.maxOfOrNull { it.at } ?: return emptyList()
        val seconds = Duration.between(start, end).toMillis() / SECOND_MS
        val excluded = ExclusionTimeline(run)
        val reasons = (1..seconds).map { excluded.reasonAt(start.plusMillis(it * SECOND_MS)) }
        // k초까지의 이동 시간. 신호 끊김은 006처럼 이동으로 센다.
        val movingAt = LongArray(seconds.toInt() + 1)
        reasons.forEachIndexed { i, reason ->
            movingAt[i + 1] = movingAt[i] + if (reason == null || reason == Exclusion.SIGNAL_LOST) SECOND_MS else 0
        }
        val route = RouteTimeline(tracking.routePoints.sortedBy { it.seq }) { at -> movingAtInstant(start, at, movingAt) }
        val cadence = tracking.cadenceSamples.groupBy { secondOf(start, it.at) }
        val heartRate =
            tracking.heartRateSamples
                .orEmpty()
                .filter { it.source == HeartRateSource.WATCH_LIVE }
                .groupBy { secondOf(start, it.at) }
        val gapWindow = LiveGapWindow()
        var previousDistance = 0.0
        return (1..seconds).map { k ->
            val at = start.plusMillis(k * SECOND_MS)
            val reason = reasons[(k - 1).toInt()]
            val movingMs = movingAt[k.toInt()]
            val distance = route.distanceAt(movingMs)
            val delta = distance - previousDistance
            previousDistance = distance
            val pace = if (reason == null && delta > 0) SECOND_MS / delta else null
            val altitude = route.altitudeAt(movingMs)
            val liveGap =
                if (reason == null && altitude != null) {
                    gapWindow.add(GapPoint(distance, altitude, movingMs))
                    gapWindow.current(pace, AltitudeSource.GNSS)
                } else {
                    null
                }
            val cadenceSample = cadence[k]?.last()
            RunSample(
                at = at,
                elapsedMs = k * SECOND_MS,
                movingMs = movingMs,
                distanceMeters = distance,
                speedMps = if (reason == null && delta > 0) delta else null,
                paceSecPerKm = pace,
                liveGap = liveGap,
                cadenceSpm = cadenceSample?.spm,
                cadenceSource = cadenceSample?.source,
                heartRateBpm = heartRate[k]?.last()?.bpm,
                heartRateTrusted = heartRate[k]?.last()?.trusted ?: true,
                altitudeMeters = altitude,
                excluded = reason != null,
                excludedReason = reason?.sampleReason,
                policyTag = null,
                paceState = null,
            )
        }
    }

    /** 두 경로 점 사이 거리(m). 재생 거리 누적에 쓴다. */
    fun distanceMeters(
        from: RoutePoint,
        to: RoutePoint,
    ): Double {
        val lat1 = Math.toRadians(from.latitude)
        val lat2 = Math.toRadians(to.latitude)
        val dLat = lat2 - lat1
        val dLon = Math.toRadians(to.longitude - from.longitude)
        val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_METERS * asin(sqrt(h))
    }

    // 경로 점 시각의 이동 시간. 그 초가 이동이면 초 안의 몫을 더한다.
    private fun movingAtInstant(
        start: Instant,
        at: Instant,
        movingAt: LongArray,
    ): Long {
        val ms = Duration.between(start, at).toMillis().coerceIn(0, (movingAt.size - 1) * SECOND_MS)
        val k = (ms / SECOND_MS).toInt()
        if (k >= movingAt.lastIndex) return movingAt.last()
        val secondMoving = movingAt[k + 1] - movingAt[k]
        return movingAt[k] + (ms - k * SECOND_MS) * secondMoving / SECOND_MS
    }

    // 시각 at이 속한 초 번호. (k-1초, k초]가 k번째 초다.
    private fun secondOf(
        start: Instant,
        at: Instant,
    ): Long {
        val ms = Duration.between(start, at).toMillis()
        return (ms + SECOND_MS - 1).floorDiv(SECOND_MS)
    }

    // 같은 초에 여럿이면 앞 순서가 우선이다(006 ExcludedReason 순서).
    private enum class Exclusion(
        val sampleReason: ExcludedReason,
    ) {
        PAUSED_MANUAL(ExcludedReason.PAUSED_MANUAL),
        PAUSED_AUTO(ExcludedReason.PAUSED_AUTO),
        STOPPED_EXCLUDED(ExcludedReason.STOPPED_EXCLUDED),
        APP_GAP(ExcludedReason.SIGNAL_LOST),
        SIGNAL_LOST(ExcludedReason.SIGNAL_LOST),
    }

    private class ExclusionTimeline(
        run: RunRecord,
    ) {
        private val end = run.tracking.endedAt ?: Instant.MAX
        private val ranges: List<Triple<Exclusion, Instant, Instant>> =
            buildList<Triple<Exclusion, Instant, Instant>> {
                run.tracking.pauses.forEach {
                    val kind = if (it.kind == PauseKind.MANUAL) Exclusion.PAUSED_MANUAL else Exclusion.PAUSED_AUTO
                    add(Triple(kind, it.startedAt, it.endedAt ?: end))
                }
                run.tracking.segments.forEach {
                    val kind =
                        when (it.kind) {
                            TrackSegmentKind.STOPPED_EXCLUDED -> Exclusion.STOPPED_EXCLUDED
                            TrackSegmentKind.APP_GAP -> Exclusion.APP_GAP
                            TrackSegmentKind.SIGNAL_LOST -> Exclusion.SIGNAL_LOST
                            TrackSegmentKind.HEADWIND -> return@forEach
                        }
                    add(Triple(kind, it.startedAt, it.endedAt ?: end))
                }
            }.sortedBy { it.second }
        private val active = mutableListOf<Triple<Exclusion, Instant, Instant>>()
        private var next = 0

        // 구간은 (startedAt, endedAt]의 초를 덮는다. at은 늘 커지는 순서로 부른다.
        fun reasonAt(at: Instant): Exclusion? {
            while (next < ranges.size && at.isAfter(ranges[next].second)) active += ranges[next++]
            active.removeAll { (_, _, to) -> at.isAfter(to) }
            return active.minByOrNull { it.first.ordinal }?.first
        }
    }

    /** 경로 점을 이동 시간 축에 놓고 보간한다. 멈춘 동안은 이동 시간이 늘지 않아 거리도 늘지 않는다(009 RouteTimeline과 같은 기준). */
    private class RouteTimeline(
        private val points: List<RoutePoint>,
        movingOf: (Instant) -> Long,
    ) {
        private val moving = LongArray(points.size) { movingOf(points[it].at) }
        private val cumulative: DoubleArray =
            DoubleArray(points.size).also { acc ->
                for (i in 1 until points.size) acc[i] = acc[i - 1] + distanceMeters(points[i - 1], points[i])
            }

        // movingMs 뒤에 오는 첫 경로 점. 이동 시간은 늘 커지는 순서로 부르므로 앞으로만 옮긴다.
        private var next = 0

        fun distanceAt(movingMs: Long): Double = interpolate(movingMs, cumulative::get) ?: 0.0

        fun altitudeAt(movingMs: Long): Double? = interpolate(movingMs) { index -> points[index].altitudeMeters ?: return null }

        private inline fun interpolate(
            movingMs: Long,
            value: (Int) -> Double,
        ): Double? {
            if (points.isEmpty()) return null
            if (movingMs <= moving.first()) return value(0)
            if (movingMs >= moving.last()) return value(points.lastIndex)
            while (moving[next] <= movingMs) next += 1
            val prev = next - 1
            val span = moving[next] - moving[prev]
            val ratio = (movingMs - moving[prev]).toDouble() / span
            return value(prev) + (value(next) - value(prev)) * ratio
        }
    }
}
