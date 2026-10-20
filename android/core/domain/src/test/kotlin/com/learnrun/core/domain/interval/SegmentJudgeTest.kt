package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.Random

// T017: 구간 판정(FR-014·017·018·029, research 5·6절)
class SegmentJudgeTest {
    private val start = Instant.parse("2026-10-19T22:05:00Z")
    private val stagePace = PaceRange(420.0, 450.0)
    private val fastPace = PaceRange(390.0, 420.0)

    private fun interval(
        kind: SegmentKind,
        durationSec: Long,
        from: Instant = start,
        heartRate: IntRange? = null,
    ) = Interval(
        index = if (kind == SegmentKind.FAST) 1 else 2,
        kind = kind,
        plannedMs = durationSec * 1_000,
        targetPace = if (kind == SegmentKind.FAST) fastPace else null,
        targetHeartRateMin = heartRate?.first,
        targetHeartRateMax = heartRate?.last,
        adjusted = false,
        originalTargetPace = null,
        startedAt = from,
        endedAt = from.plusSeconds(durationSec),
        movingMs = durationSec * 1_000,
        averagePaceSecPerKm = null,
        inRangeTimeRatio = null,
        inHeartRateRangeRatio = null,
        excluded = false,
        excludedReason = null,
    )

    // [fromSec]부터 [count]초 동안 같은 페이스.
    private fun paces(
        fromSec: Long,
        count: Int,
        pace: Double?,
        base: Instant = start,
    ) = (0 until count).map { PaceSecond(base.plusSeconds(fromSec + it), pace) }

    private fun gap(
        kind: TrackSegmentKind,
        fromSec: Long,
        durationSec: Long,
        seq: Int = 0,
    ) = TrackSegment(seq, kind, start.plusSeconds(fromSec), start.plusSeconds(fromSec + durationSec), null, null, announced = false)

    private fun tracking(
        segments: List<TrackSegment> = emptyList(),
        pauses: List<Pause> = emptyList(),
        heartRates: List<HeartRateSample>? = null,
    ) = Tracking.empty().copy(segments = segments, pauses = pauses, heartRateSamples = heartRates)

    private fun judge(
        interval: Interval,
        paceSeconds: List<PaceSecond>,
        tracking: Tracking = tracking(),
        status: SegmentStatus = SegmentStatus.DONE,
    ) = SegmentJudge.judge(interval, status, stagePace, paceSeconds, tracking)

    @Test
    fun `빠른 구간 느림 30초와 범위 안 30초면 0_5다`() {
        val result = judge(interval(SegmentKind.FAST, 60), paces(0, 30, 480.0) + paces(30, 30, 405.0))

        assertEquals(0.5, result.inRangeTimeRatio)
        assertFalse(result.excluded)
        assertNull(result.excludedReason)
        assertEquals(60_000, result.movingMs)
        assertEquals(60_000, result.judgedMs)
    }

    @Test
    fun `빠른 구간에서 목표보다 빠르거나 페이스가 없는 초는 미달이다`() {
        val result = judge(interval(SegmentKind.FAST, 60), paces(0, 15, 360.0) + paces(15, 15, null) + paces(30, 30, 390.0))

        assertEquals(0.5, result.inRangeTimeRatio)
    }

    @Test
    fun `회복 구간은 스테이지 범위 빠른 쪽보다 느리거나 같은 초 비율이다`() {
        // 7:00보다 빠른 30초는 미달, 7:00 정각 30초와 8:00 60초는 달성.
        val result = judge(interval(SegmentKind.RECOVERY, 120), paces(0, 30, 400.0) + paces(30, 30, 420.0) + paces(60, 60, 480.0))

        assertEquals(0.75, result.inRangeTimeRatio)
        assertFalse(result.excluded)
    }

    @Test
    fun `회복 구간 걷기는 항상 달성이다`() {
        val walking = judge(interval(SegmentKind.RECOVERY, 120), paces(0, 120, 900.0))
        // 걷다 멈춰 페이스가 없는 초도 달성이다.
        val stopped = judge(interval(SegmentKind.RECOVERY, 120), paces(0, 60, 900.0) + paces(60, 60, null))

        assertEquals(1.0, walking.inRangeTimeRatio)
        assertEquals(1.0, stopped.inRangeTimeRatio)
    }

    @Test
    fun `SIGNAL_LOST 초는 분모와 분자에서 빼고 남은 판정 초로 계산한다`() {
        // 처음 20초 범위 안(그중 10초가 신호 끊김), 나머지 40초 느림 → 10 / 50.
        val result =
            judge(
                interval(SegmentKind.FAST, 60),
                paces(0, 20, 405.0) + paces(20, 40, 480.0),
                tracking(segments = listOf(gap(TrackSegmentKind.SIGNAL_LOST, 10, 10))),
            )

        assertEquals(10.0 / 50, result.inRangeTimeRatio)
        assertEquals(50_000, result.judgedMs)
        assertFalse(result.excluded)
        assertNull(result.excludedReason)
    }

    @Test
    fun `자동 일시정지 꺼짐 1분 구간 중 20초 멈춤이면 나머지 40초로 판정한다`() {
        val result =
            judge(
                interval(SegmentKind.FAST, 60),
                paces(0, 20, 405.0) + paces(20, 20, null) + paces(40, 20, 480.0),
                tracking(segments = listOf(gap(TrackSegmentKind.STOPPED_EXCLUDED, 20, 20))),
            )

        assertEquals(0.5, result.inRangeTimeRatio)
        assertEquals(60_000, result.movingMs)
        assertEquals(40_000, result.judgedMs)
        assertFalse(result.excluded)
    }

    @Test
    fun `판정 초가 이동 초의 50% 미만이면 구간 전체를 뺀다`() {
        val stopped =
            judge(
                interval(SegmentKind.FAST, 60),
                paces(0, 60, 405.0),
                tracking(segments = listOf(gap(TrackSegmentKind.STOPPED_EXCLUDED, 10, 40))),
            )
        val signalLost =
            judge(
                interval(SegmentKind.FAST, 60),
                paces(0, 60, 405.0),
                tracking(segments = listOf(gap(TrackSegmentKind.SIGNAL_LOST, 10, 40))),
            )
        // 정확히 50%면 판정한다.
        val half =
            judge(
                interval(SegmentKind.FAST, 60),
                paces(0, 60, 405.0),
                tracking(segments = listOf(gap(TrackSegmentKind.SIGNAL_LOST, 0, 30))),
            )

        assertTrue(stopped.excluded)
        assertEquals(ExcludedReason.STOPPED_EXCLUDED, stopped.excludedReason)
        assertNull(stopped.inRangeTimeRatio)
        assertEquals(20_000, stopped.judgedMs)
        assertEquals(ExcludedReason.SIGNAL_LOST, signalLost.excludedReason)
        assertFalse(half.excluded)
        assertEquals(1.0, half.inRangeTimeRatio)
    }

    @Test
    fun `APP_GAP은 이동 시간에서 빼고 판정 초 비율에는 넣지 않는다`() {
        // 1분 구간 중 앱 공백 40초 → 이동 20초, 판정 20초로 그대로 판정한다.
        val partial =
            judge(
                interval(SegmentKind.FAST, 60),
                paces(0, 10, 405.0) + paces(50, 10, 480.0),
                tracking(segments = listOf(gap(TrackSegmentKind.APP_GAP, 10, 40))),
            )
        // 구간 전체가 앱 공백이면 이동 초 0이라 APP_GAP으로 뺀다.
        val whole =
            judge(
                interval(SegmentKind.RECOVERY, 120),
                emptyList(),
                tracking(segments = listOf(gap(TrackSegmentKind.APP_GAP, 0, 120))),
            )

        assertEquals(20_000, partial.movingMs)
        assertEquals(20_000, partial.judgedMs)
        assertFalse(partial.excluded)
        assertEquals(0.5, partial.inRangeTimeRatio)
        assertTrue(whole.excluded)
        assertEquals(0, whole.movingMs)
        assertEquals(ExcludedReason.APP_GAP, whole.excludedReason)
    }

    @Test
    fun `앱 공백 55초가 낀 DONE 빠른 구간은 이동 60초 기준으로 판정하고 제외하지 않는다`() {
        // 벽시계 115초 중 30초 지점부터 55초 앱 공백. 엔진 이동 시간은 계획 길이 60초를 채워야 구간이 끝난다.
        val result =
            judge(
                interval(SegmentKind.FAST, 115),
                paces(0, 30, 405.0) + paces(85, 30, 405.0),
                tracking(segments = listOf(gap(TrackSegmentKind.APP_GAP, 30, 55))),
            )

        assertEquals(60_000, result.movingMs)
        assertEquals(60_000, result.judgedMs)
        assertFalse(result.excluded)
        assertNull(result.excludedReason)
        assertEquals(1.0, result.inRangeTimeRatio)
    }

    @Test
    fun `같은 초에 페이스가 여러 개면 목록의 마지막 값을 쓴다`() {
        // 매초 정각 값과 0.5초 뒤 값이 같은 초로 겹친다.
        fun overlapped(
            first: Double,
            second: Double,
        ): List<PaceSecond> =
            (0 until 60L).flatMap {
                listOf(
                    PaceSecond(start.plusSeconds(it), first),
                    PaceSecond(start.plusMillis(it * 1_000 + 500), second),
                )
            }

        val slowThenFast = overlapped(480.0, 405.0)
        val fastThenSlow = overlapped(405.0, 480.0)

        assertEquals(1.0, judge(interval(SegmentKind.FAST, 60), slowThenFast).inRangeTimeRatio)
        assertEquals(0.0, judge(interval(SegmentKind.FAST, 60), fastThenSlow).inRangeTimeRatio)
        assertEquals(60_000, judge(interval(SegmentKind.FAST, 60), slowThenFast).judgedMs)
    }

    @Test
    fun `제외 사유는 실제로 제외를 일으킨 사유 중 001 순서의 첫 번째다`() {
        val gaps =
            listOf(
                gap(TrackSegmentKind.APP_GAP, 0, 15, seq = 0),
                gap(TrackSegmentKind.STOPPED_EXCLUDED, 15, 15, seq = 1),
                gap(TrackSegmentKind.SIGNAL_LOST, 30, 10, seq = 2),
            )
        val withoutPause = judge(interval(SegmentKind.FAST, 60), paces(0, 60, 405.0), tracking(segments = gaps))
        val pause = Pause(start.plusSeconds(60), start.plusSeconds(70), PauseKind.MANUAL)
        val withPause =
            judge(
                interval(SegmentKind.FAST, 70),
                paces(0, 60, 405.0),
                tracking(segments = gaps, pauses = listOf(pause)),
            )
        val headwind = gap(TrackSegmentKind.HEADWIND, 30, 30, seq = 2).copy(headingDegrees = 0.0, headwindMps = 5.0)
        val stoppedAndGap = judge(interval(SegmentKind.FAST, 60), paces(0, 60, 405.0), tracking(segments = gaps.dropLast(1) + headwind))

        assertEquals(ExcludedReason.SIGNAL_LOST, withoutPause.excludedReason)
        // 일시정지·앱 공백은 판정 초를 줄이지 않아 판정 초 부족의 사유가 아니다.
        assertEquals(ExcludedReason.SIGNAL_LOST, withPause.excludedReason)
        // HEADWIND는 제외 사유가 아니라 그대로 판정 초다. 이동 45초 중 판정 30초.
        assertFalse(stoppedAndGap.excluded)
        assertEquals(45_000, stoppedAndGap.movingMs)
        assertEquals(30_000, stoppedAndGap.judgedMs)
    }

    @Test
    fun `UNFINISHED 구간은 판정 시간과 관계없이 UNFINISHED로 뺀다`() {
        val unfinished = judge(interval(SegmentKind.RECOVERY, 60), paces(0, 60, 480.0), status = SegmentStatus.UNFINISHED)
        val withSignalLost =
            judge(
                interval(SegmentKind.FAST, 60),
                paces(0, 60, 405.0),
                tracking(segments = listOf(gap(TrackSegmentKind.SIGNAL_LOST, 0, 5))),
                status = SegmentStatus.UNFINISHED,
            )

        assertTrue(unfinished.excluded)
        assertEquals(ExcludedReason.UNFINISHED, unfinished.excludedReason)
        assertNull(unfinished.inRangeTimeRatio)
        assertEquals(ExcludedReason.UNFINISHED, withSignalLost.excludedReason)
    }

    @Test
    fun `일시정지만 있던 구간은 이동 시간으로 그대로 판정한다`() {
        // 빠른 구간 20초 시점에 40초 일시정지 뒤 재개. 벽시계 100초, 이동 60초.
        val pause = Pause(start.plusSeconds(20), start.plusSeconds(60), PauseKind.MANUAL)
        val result =
            judge(
                interval(SegmentKind.FAST, 100),
                paces(0, 20, 405.0) + paces(60, 40, 480.0),
                tracking(pauses = listOf(pause)),
            )

        assertFalse(result.excluded)
        assertNull(result.excludedReason)
        assertEquals(60_000, result.movingMs)
        assertEquals(20.0 / 60, result.inRangeTimeRatio)
    }

    @Test
    fun `이동 시간이 없는 구간은 PAUSED·APP_GAP 중 첫 번째로 뺀다`() {
        val pause = Pause(start, null, PauseKind.AUTO)
        val result = judge(interval(SegmentKind.FAST, 60), emptyList(), tracking(pauses = listOf(pause)))
        // 앞 30초 앱 공백, 뒤 30초 일시정지.
        val both =
            judge(
                interval(SegmentKind.FAST, 60),
                emptyList(),
                tracking(
                    segments = listOf(gap(TrackSegmentKind.APP_GAP, 0, 30)),
                    pauses = listOf(Pause(start.plusSeconds(30), start.plusSeconds(60), PauseKind.MANUAL)),
                ),
            )

        assertTrue(result.excluded)
        assertEquals(ExcludedReason.PAUSED, result.excludedReason)
        assertTrue(both.excluded)
        assertEquals(ExcludedReason.PAUSED, both.excludedReason)
    }

    @Test
    fun `워밍업과 쿨다운은 판정하지 않는다`() {
        listOf(SegmentKind.WARMUP, SegmentKind.COOLDOWN).forEach { kind ->
            val result = judge(interval(kind, 180), paces(0, 180, 405.0))

            assertNull(result.inRangeTimeRatio, "$kind")
            assertNull(result.inHeartRateRangeRatio, "$kind")
            assertFalse(result.excluded, "$kind")
            assertNull(result.excludedReason, "$kind")
        }
    }

    @Test
    fun `쿨다운이 끝난 뒤의 초는 어느 구간 판정에도 들어가지 않는다`() {
        // 회복 구간(0~120초) → 쿨다운(120~300초) → 쿨다운 뒤 범위 밖 페이스 120초.
        val recovery = interval(SegmentKind.RECOVERY, 120)
        val cooldown = interval(SegmentKind.COOLDOWN, 180, from = start.plusSeconds(120))
        val all = paces(0, 120, 480.0) + paces(120, 180, 500.0) + paces(300, 120, 300.0)

        val recoveryResult = judge(recovery, all)
        val cooldownResult = judge(cooldown, all)

        assertEquals(1.0, recoveryResult.inRangeTimeRatio)
        assertEquals(120_000, recoveryResult.movingMs)
        assertEquals(180_000, cooldownResult.movingMs)
        assertNull(cooldownResult.inRangeTimeRatio)
        assertFalse(cooldownResult.excluded)
    }

    @Test
    fun `시작하지 않은 구간은 비어 있다`() {
        val planned = interval(SegmentKind.FAST, 60).copy(startedAt = null, endedAt = null)

        assertEquals(SegmentJudgement.NOT_STARTED, judge(planned, emptyList(), status = SegmentStatus.PLANNED))
    }

    // 심박

    private fun heartRates(
        everySec: Long,
        count: Int,
        bpm: (Int) -> Int,
        trusted: Boolean = true,
        fromSec: Long = 0,
    ) = (0 until count).map {
        HeartRateSample(it, start.plusSeconds(fromSec + it * everySec), bpm(it), trusted, HeartRateSource.WATCH_LIVE)
    }

    private val fastHeartRate = 152..171

    @Test
    fun `심박은 신뢰 샘플을 5초 유지한 시간 가중 비율이다`() {
        // 5초 간격 12개, 앞 6개만 범위 안 → 30 / 60.
        val samples = heartRates(5, 12, { if (it < 6) 160 else 180 })
        val result = judge(interval(SegmentKind.FAST, 60, heartRate = fastHeartRate), paces(0, 60, 405.0), tracking(heartRates = samples))

        assertEquals(0.5, result.inHeartRateRangeRatio)
    }

    @Test
    fun `심박 분모는 구간 이동 시간이고 덮인 비율 50% 미만이면 null이다`() {
        val heartInterval = interval(SegmentKind.FAST, 60, heartRate = fastHeartRate)
        // 10초 간격이면 5초씩만 덮어 30/60, 모두 범위 안이어도 분모가 이동 시간이라 0.5.
        val half = SegmentJudge.heartRateRatio(heartInterval, tracking(heartRates = heartRates(10, 6, { 160 })))
        // 5초 간격 5개(25초)만 덮으면 null.
        val sparse = SegmentJudge.heartRateRatio(heartInterval, tracking(heartRates = heartRates(5, 5, { 160 })))
        // 신뢰 표시가 없는 샘플은 덮지 않는다.
        val untrusted = SegmentJudge.heartRateRatio(heartInterval, tracking(heartRates = heartRates(5, 12, { 160 }, trusted = false)))

        assertEquals(0.5, half)
        assertNull(sparse)
        assertNull(untrusted)
    }

    @Test
    fun `심박 샘플은 다음 샘플이 오면 5초 전이라도 유지를 멈춘다`() {
        // 2초 간격 30개: 앞 15개(30초)는 범위 안, 뒤 15개는 밖 → 30 / 60.
        val samples = heartRates(2, 30, { if (it < 15) 160 else 100 })

        val ratio = SegmentJudge.heartRateRatio(interval(SegmentKind.FAST, 60, heartRate = fastHeartRate), tracking(heartRates = samples))

        assertEquals(0.5, ratio)
    }

    @Test
    fun `구간 밖 샘플이 많고 순서가 섞여도 같은 값이다`() {
        val heartInterval = interval(SegmentKind.FAST, 60, heartRate = fastHeartRate)
        val inside = heartRates(5, 12, { if (it < 6) 160 else 180 })
        // 구간 시작 10초 전까지 매초 범위 안 심박, 구간 끝부터 매초 범위 밖 심박. 둘 다 구간에 걸치지 않는다.
        val before = (0 until 5_000).map { HeartRateSample(100 + it, start.minusSeconds(10L + it), 160, true, HeartRateSource.WATCH_LIVE) }
        val after = (0 until 5_000).map { HeartRateSample(10_000 + it, start.plusSeconds(60L + it), 100, true, HeartRateSource.WATCH_LIVE) }
        val mixed = (before + inside + after).shuffled(Random(7))

        assertEquals(
            SegmentJudge.heartRateRatio(heartInterval, tracking(heartRates = inside)),
            SegmentJudge.heartRateRatio(heartInterval, tracking(heartRates = mixed)),
        )
        assertEquals(0.5, SegmentJudge.heartRateRatio(heartInterval, tracking(heartRates = mixed)))
    }

    @Test
    fun `목표 심박이나 심박 기록이 없으면 null이다`() {
        val samples = heartRates(5, 12, { 160 })

        assertNull(SegmentJudge.heartRateRatio(interval(SegmentKind.FAST, 60), tracking(heartRates = samples)))
        assertNull(SegmentJudge.heartRateRatio(interval(SegmentKind.FAST, 60, heartRate = fastHeartRate), tracking(heartRates = null)))
    }
}
