package com.learnrun.core.fixtures

import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeatherHour
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** 이동 시간 축 위에 끼어드는 비이동 구간. 일시정지는 pauses, 나머지는 segments로 간다. */
internal enum class GapKind {
    MANUAL_PAUSE,
    STOPPED,
    APP_GAP,
}

internal data class TimelineGap(
    val atMovingMs: Long,
    val durationMs: Long,
    val kind: GapKind,
)

internal data class HeartRateSpec(
    val startBpm: Int,
    val peakBpm: Int,
    val source: HeartRateSource,
)

/** 표본 tracking 하나의 입력. 수치는 표본일 뿐 006·009 계산 규칙이 아니다. */
internal data class TrackSpec(
    val startedAt: Instant,
    val distanceMeters: Double,
    val paceSecPerKm: Double,
    val gaps: List<TimelineGap> = emptyList(),
    // 이동 시간 기준 신호 끊김 구간. 이 안에서는 위치 표본을 남기지 않는다.
    val signalLost: List<LongRange> = emptyList(),
    val headwind: LongRange? = null,
    val cadence: CadenceSource? = CadenceSource.PHONE,
    val heartRate: HeartRateSpec? = null,
    val withGap: Boolean = true,
    val endReason: TrackingEndReason = TrackingEndReason.USER,
    val completed: Boolean? = true,
    val goalDistanceMeters: Double? = null,
    val inProgress: Boolean = false,
    // km마다 페이스를 이 비율 안에서 흔든다. 여정 판정 표본은 결과가 owner 난수에 따라 바뀌지 않게 좁힌다.
    val paceNoiseRatio: Double = DEFAULT_PACE_NOISE_RATIO,
)

internal const val DEFAULT_PACE_NOISE_RATIO = 0.04

/** [TrackSpec]으로 만든 tracking과 이동 시간 ↔ 시각·거리 변환. */
internal class SampleTrack private constructor(
    val spec: TrackSpec,
    private val kmPaces: List<Double>,
) {
    private val kmCount = kmPaces.size
    private val remainderMeters = spec.distanceMeters - 1_000.0 * kmCount
    private val kmMs = kmPaces.map { (it * 1_000).roundToLong() }
    private val cumulativeMs = kmMs.runningFold(0L) { acc, ms -> acc + ms }

    val movingMs: Long = movingAt(spec.distanceMeters)
    val elapsedMs: Long = movingMs + spec.gaps.sumOf { it.durationMs }
    val endedAt: Instant? = if (spec.inProgress) null else spec.startedAt.plusMillis(elapsedMs)

    lateinit var tracking: Tracking
        private set

    private fun paceOf(km: Int): Double = if (km < kmCount) kmPaces[km] else spec.paceSecPerKm

    /** 그 거리까지의 이동 시간(ms). pace(sec/km)는 m당 ms와 같다. */
    fun movingAt(distanceMeters: Double): Long {
        val km = minOf(floor(distanceMeters / 1_000).toInt(), kmCount)
        val within = distanceMeters - 1_000.0 * km
        return cumulativeMs[km] + (within * paceOf(km)).roundToLong()
    }

    fun distanceAt(movingMs: Long): Double {
        val km = (0 until kmCount).firstOrNull { movingMs < cumulativeMs[it + 1] } ?: kmCount
        return 1_000.0 * km + (movingMs - cumulativeMs[km]) / paceOf(km)
    }

    /** 이동 시간 [movingMs] 지점의 실제 시각. 그 앞에 끼어든 비이동 구간 길이를 더한다. */
    fun wall(movingMs: Long): Instant =
        spec.startedAt.plusMillis(movingMs + spec.gaps.filter { it.atMovingMs < movingMs }.sumOf { it.durationMs })

    /** 비이동 구간에서 끊은 연속 이동 구간들(이동 시간 기준 시작..끝). 일시정지·멈춤·앱 공백 모두 연속을 끊는다. */
    fun continuousStretches(): List<LongRange> {
        val cuts =
            spec.gaps
                .map { it.atMovingMs }
                .filter { it in 1 until movingMs }
                .distinct()
                .sorted()
        return (listOf(0L) + cuts).zip(cuts + movingMs).map { (from, to) -> from..to }
    }

    private fun gapStart(gap: TimelineGap): Instant = wall(gap.atMovingMs)

    private fun build(random: Random): Tracking {
        val sampleTimes = (0..movingMs step SAMPLE_INTERVAL_MS).toList()
        val routePoints =
            sampleTimes
                .filter { m -> spec.signalLost.none { m in it } }
                .mapIndexed { seq, m ->
                    val d = distanceAt(m)
                    RoutePoint(
                        seq = seq,
                        at = wall(m),
                        latitude = round6(START_LAT + d / METERS_PER_DEGREE),
                        longitude = round6(START_LON + 0.002 * sin(d / 400)),
                        altitudeMeters = round1(30 + 6 * sin(d / 700)),
                        accuracyMeters = round1(3 + random.nextDouble() * 5),
                    )
                }
        val splits = splits(kmPaces)
        // GAP 확정은 종료 뒤 보충 묶음이라 진행 중 run에는 없다.
        val gapSplits = if (spec.withGap && !spec.inProgress) splits(kmPaces.map { round1(it * 0.98) }) else emptyList()
        val cadenceSamples =
            spec.cadence?.let { source ->
                sampleTimes.mapIndexed { seq, m -> CadenceSample(seq, wall(m), round1(162 + random.nextDouble() * 8), source) }
            } ?: emptyList()
        val heartRateSamples =
            spec.heartRate?.let { hr ->
                sampleTimes.mapIndexed { seq, m ->
                    val trend = hr.startBpm + (hr.peakBpm - hr.startBpm) * m.toDouble() / maxOf(movingMs, 1)
                    HeartRateSample(seq, wall(m), (trend + random.nextInt(-2, 3)).roundToLong().toInt(), trusted = true, source = hr.source)
                }
            }
        val pauses =
            spec.gaps
                .filter { it.kind == GapKind.MANUAL_PAUSE }
                .map {
                    val start = gapStart(it)
                    Pause(start, start.plusMillis(it.durationMs), PauseKind.MANUAL)
                }
        val segments =
            buildList {
                spec.gaps.forEach { gap ->
                    val kind =
                        when (gap.kind) {
                            GapKind.STOPPED -> TrackSegmentKind.STOPPED_EXCLUDED
                            GapKind.APP_GAP -> TrackSegmentKind.APP_GAP
                            else -> return@forEach
                        }
                    val start = gapStart(gap)
                    add(Triple(kind, start, start.plusMillis(gap.durationMs)))
                }
                spec.signalLost.forEach { add(Triple(TrackSegmentKind.SIGNAL_LOST, wall(it.first), wall(it.last))) }
                spec.headwind?.let { add(Triple(TrackSegmentKind.HEADWIND, wall(it.first), wall(it.last))) }
            }.sortedBy { it.second }
                .mapIndexed { seq, (kind, start, end) ->
                    val headwind = kind == TrackSegmentKind.HEADWIND
                    TrackSegment(
                        seq = seq,
                        kind = kind,
                        startedAt = start,
                        endedAt = end,
                        headingDegrees = if (headwind) 270.0 else null,
                        headwindMps = if (headwind) 3.2 else null,
                        announced = headwind,
                    )
                }
        val completed = if (spec.inProgress) null else spec.completed
        val goalCompletedAt =
            spec.goalDistanceMeters
                ?.takeIf { completed == true && it <= spec.distanceMeters }
                ?.let { wall(movingAt(it)) }
        return Tracking(
            endedAt = endedAt,
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            maxContinuousMovingMs = null,
            durationGoalAchieved = null,
            distanceMeters = spec.distanceMeters,
            averagePaceSecPerKm = if (spec.distanceMeters > 0) round1(movingMs / spec.distanceMeters) else null,
            routePoints = routePoints,
            splits = splits,
            gapSplits = gapSplits,
            cadenceSamples = cadenceSamples,
            stepCount = if (cadenceSamples.isEmpty()) null else cadenceSamples.sumOf { it.spm * SAMPLE_INTERVAL_MS / 60_000 }.roundToLong(),
            pauses = pauses,
            weather =
                listOf(
                    WeatherHour(
                        at = spec.startedAt.truncatedTo(ChronoUnit.HOURS),
                        windSpeedMps = round1(1.5 + random.nextDouble() * 3),
                        windDirectionDegrees = round1(random.nextDouble() * 359),
                    ),
                ),
            heartRateSamples = heartRateSamples,
            fatigueSignals = emptyList(),
            voiceLogs = emptyList(),
            trackingEndReason = if (spec.inProgress) null else spec.endReason,
            segments = segments,
            completed = completed,
            goalCompletedAt = goalCompletedAt,
            cadenceValid = spec.cadence != null,
            // TrackingPatch에 규칙 버전이 없어 진행 중에는 비워 둔다.
            trackingRuleVersion = SampleVersions.TRACKING,
            fatigueEvaluation = null,
        )
    }

    private fun splits(paces: List<Double>): List<Split> =
        buildList {
            paces.forEachIndexed { index, pace -> add(Split(index, 1_000.0, (pace * 1_000).roundToLong(), pace)) }
            if (remainderMeters >= 1.0) {
                val ms = (remainderMeters * spec.paceSecPerKm).roundToLong()
                add(Split(kmCount, round1(remainderMeters), ms, round1(ms / remainderMeters)))
            }
        }

    companion object {
        private const val SAMPLE_INTERVAL_MS = 30_000L
        private const val START_LAT = 37.5665
        private const val START_LON = 126.9780
        private const val METERS_PER_DEGREE = 111_320.0

        fun create(
            spec: TrackSpec,
            random: Random,
        ): SampleTrack {
            val kmCount = floor(spec.distanceMeters / 1_000).toInt()
            val paces = List(kmCount) { round1(spec.paceSecPerKm * (1 + (random.nextDouble() * 2 - 1) * spec.paceNoiseRatio)) }
            return SampleTrack(spec, paces).also { it.tracking = it.build(random) }
        }
    }
}

/** 1km GAP 구간 페이스 변동계수. 완주 구간이 2개 미만이면 null(data-model 5절). 표본 값이다. */
internal fun splitPaceCv(gapSplits: List<Split>): Double? {
    val paces = gapSplits.filter { it.distanceMeters >= 1_000.0 }.mapNotNull { it.paceSecPerKm }
    if (paces.size < 2) return null
    val mean = paces.average()
    val variance = paces.sumOf { (it - mean) * (it - mean) } / paces.size
    return Math.round(sqrt(variance) / mean * 10_000) / 10_000.0
}

internal fun round1(value: Double): Double = Math.round(value * 10) / 10.0

// 실제 값보다 커지지 않게 소수 첫째 자리에서 내린다.
internal fun floor1(value: Double): Double = floor(value * 10) / 10.0

internal fun round2(value: Double): Double = Math.round(value * 100) / 100.0

internal fun round6(value: Double): Double = Math.round(value * 1_000_000) / 1_000_000.0
