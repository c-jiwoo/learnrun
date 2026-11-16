package com.learnrun.wear.run

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.tracking.CadenceDiagnostics
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.core.fixtures.watch.WatchScenarios
import com.learnrun.wear.sensor.WearSensorSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.math.abs

/** 013 US6 T036: 006 재생 표본으로 거리·구간·멈춤·신호 불량·목표 달성·강제 종료 복구를 본다. */
class WearRunEngineTest {
    private val second = 1_000_000_000L
    private val startedAt = TrackReplaySource.DEFAULT_START

    private fun prep(start: StartRequest = TrackingStarts.maintenance25Min(mode = RunMode.WATCH)): WatchPrepEnvelope =
        WatchPrepEnvelope(
            RunStartRequest(start.copy(startSnapshot = null)),
            requireNotNull(start.startSnapshot),
            startedAt.minusSeconds(30),
        )

    private fun engine(
        prep: WatchPrepEnvelope = prep(),
        startNanos: Long = 0,
    ) = WearRunEngine(prep, startedAt, startNanos)

    @Test
    fun `snapshot 조회는 진단 상태를 바꾸지 않고 tick이 현재 시각의 만료를 기록한다`() {
        val lines = mutableListOf<String>()
        val engine = WearRunEngine(prep(), startedAt, 0, cadenceDiagnostics = CadenceDiagnostics(lines::add))
        engine.onSample(WearSensorSample(0, null, 170.0, true))
        val received = lines.toList()

        repeat(2) { engine.snapshot }
        assertEquals(received, lines)
        engine.tick(5 * second)
        assertEquals(170.0, engine.snapshot.cadenceSpm)
        val afterTick = lines.toList()
        repeat(2) { engine.snapshot }
        assertEquals(afterTick, lines)
        engine.tick(5 * second + 1_000_000)
        assertNull(engine.snapshot.cadenceSpm)
        val decisions = lines.filter { it.startsWith("stage=display_candidate") }
        assertEquals(listOf("available", "expired"), decisions.map { it.substringAfter("reason=") })
        assertTrue(decisions.last().contains("nowMs=5001"))
    }

    @Test
    fun `직접 센서 입력의 0 이하 심박은 비우고 양수 이상치는 종료 기록에 보존한다`() {
        val engine = engine()
        for ((index, bpm) in listOf(0, -1, 1, 29, 231).withIndex()) {
            val nanos = (index + 1) * second
            engine.onSample(WearSensorSample(nanos, bpm, 170.0, trusted = true))
            engine.tick(nanos)
        }
        val tracking = engine.finish(6 * second, FinishReason.USER)

        assertEquals(listOf(1, 29, 231), tracking.heartRateSamples!!.map { it.bpm })
        assertTrue(tracking.heartRateSamples!!.all { !it.trusted })
        assertTrue(tracking.validate() is com.learnrun.core.domain.common.DomainResult.Success)
    }

    /** [track]을 1초씩 재생한다. 위치는 그 초까지 온 점을 넣고 심박·케이던스는 매초 하나씩 넣는다. */
    private fun WearRunEngine.replay(
        track: ReplayTrack,
        fromSecond: Int = 1,
        toSecond: Int = (track.durationMs / 1_000).toInt(),
        nanosOffset: Long = 0,
        onTick: (Int, WearRunEngine.TickResult) -> Unit = { _, _ -> },
    ) {
        val fixes = track.fixes.filter { it.elapsedRealtimeNanos / second in fromSecond - 1 until toSecond }.iterator()
        var next: LocationFix? = if (fixes.hasNext()) fixes.next() else null
        for (s in fromSecond..toSecond) {
            val nowNanos = s * second + nanosOffset
            while (next != null && next.elapsedRealtimeNanos + nanosOffset <= nowNanos) {
                onLocation(next.copy(elapsedRealtimeNanos = next.elapsedRealtimeNanos + nanosOffset))
                next = if (fixes.hasNext()) fixes.next() else null
            }
            onSample(WearSensorSample(nowNanos, 150, null, trusted = true))
            onSample(WearSensorSample(nowNanos, null, 170.0, trusted = true))
            onTick(s, tick(nowNanos))
        }
    }

    private fun load(stream: ReplayStream) = TrackReplaySource.load(stream)

    @Test
    fun `400m 트랙 5바퀴 거리를 3퍼센트 안에서 재고 1km 구간을 낸다`() {
        val track = load(ReplayStream.TRACK_400M_5LAPS)
        val engine = engine()

        engine.replay(track)
        val tracking = engine.finish((track.durationMs / 1_000) * second, FinishReason.USER)

        val error = abs(tracking.distanceMeters - track.expectedDistanceMeters) / track.expectedDistanceMeters
        assertTrue(error <= 0.03, "거리 오차 ${error * 100}%: ${tracking.distanceMeters} vs ${track.expectedDistanceMeters}")
        assertEquals(listOf(0, 1), tracking.splits.take(2).map { it.index })
        assertTrue(tracking.splits.last().distanceMeters < 1_000.0)
        assertEquals(TrackingEndReason.USER, tracking.trackingEndReason)
        assertEquals(TrackingRuleConfig.DEFAULT.version, tracking.trackingRuleVersion)
        assertEquals(false, tracking.completed)
        assertNotNull(tracking.endedAt)
        assertTrue(tracking.heartRateSamples.orEmpty().isNotEmpty())
        assertTrue(tracking.cadenceSamples.isNotEmpty())
    }

    @Test
    fun `신호 대기로 멈추면 일시정지 없이 멈춤 구간을 남기고 이동 시간에서 뺀다`() {
        val track = load(ReplayStream.SIGNAL_WAIT_30S)
        val engine = engine()

        engine.replay(track)
        val tracking = engine.finish((track.durationMs / 1_000) * second, FinishReason.USER)

        assertTrue(tracking.pauses.isEmpty())
        val stopped = tracking.segments.filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
        assertEquals(1, stopped.size)
        val stoppedMs = Duration.between(stopped.single().startedAt, stopped.single().endedAt).toMillis()
        assertTrue(stoppedMs in 20_000..40_000, "멈춤 ${stoppedMs}ms")
        assertTrue(tracking.movingMs < tracking.elapsedMs)
    }

    // S15P31E104-569: 멈춘 채 일시정지하고 재개하면 멈춤 구간이 열린 채 남아 재개 뒤 달린 시간이 판정에서 빠졌다. 휴대폰과 같게 닫는다.
    @Test
    fun `멈춘 채 일시정지하면 멈춤 구간을 일시정지 시각에 닫고 재개 뒤 달린 시간은 판정에 남는다`() {
        val track =
            TrackReplaySource.legs(
                ReplayStream.SIGNAL_WAIT_30S,
                listOf(
                    TrackReplaySource.Leg(60, 2.5, 90.0),
                    TrackReplaySource.Leg(30, 0.0, 90.0, spm = 0.0),
                    TrackReplaySource.Leg(300, 2.5, 90.0),
                ),
                jitterMeters = 1.0,
            )
        val engine = engine()
        engine.replay(track, toSecond = 80)
        engine.pause(80 * second)
        engine.resume(90 * second)
        engine.replay(track, fromSecond = 91)
        val tracking = engine.finish(390 * second, FinishReason.USER)

        val pause = tracking.pauses.single()
        val stopped = tracking.segments.filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
        assertEquals(1, stopped.size)
        assertEquals(pause.startedAt, stopped.single().endedAt)
    }

    @Test
    fun `터널처럼 위치가 끊기면 신호 불량 구간을 남기고 거리를 메우지 않는다`() {
        val track = load(ReplayStream.TUNNEL_60S)
        val engine = engine()

        engine.replay(track)
        val tracking = engine.finish((track.durationMs / 1_000) * second, FinishReason.USER)

        val lost = tracking.segments.filter { it.kind == TrackSegmentKind.SIGNAL_LOST }
        assertEquals(1, lost.size)
        val error = abs(tracking.distanceMeters - track.expectedDistanceMeters) / track.expectedDistanceMeters
        assertTrue(error <= 0.03, "거리 오차 ${error * 100}%")
    }

    // S15P31E104-602: 끊긴 앞뒤의 선 점이나 정확도 나쁜 점의 속도 0으로 공백까지 멈춤을 확정하지 않는다(휴대폰과 같다).
    @Test
    fun `끊긴 앞뒤의 선 점과 정확도 나쁜 점으로는 멈춤 구간을 만들지 않는다`() {
        val clean =
            TrackReplaySource.legs(
                ReplayStream.SIGNAL_WAIT_30S,
                listOf(
                    TrackReplaySource.Leg(60, 2.5, 90.0),
                    TrackReplaySource.Leg(41, 0.0, 90.0, spm = 0.0),
                    TrackReplaySource.Leg(30, 0.0, 90.0),
                    TrackReplaySource.Leg(60, 2.5, 90.0),
                ),
                jitterMeters = 1.0,
            )
        // 61~99초는 위치가 없고, 101~130초는 정확도 40m에 속도 0인 점만 온다.
        val track =
            ReplayTrack(
                stream = clean.stream,
                durationMs = clean.durationMs,
                fixes =
                    clean.fixes
                        .filterNot { it.elapsedRealtimeNanos / second in 61L..99L }
                        .map { if (it.elapsedRealtimeNanos / second in 101L..130L) it.copy(accuracyMeters = 40.0) else it },
                steps = clean.steps,
                pressure = clean.pressure,
                weather = clean.weather,
                expectedDistanceMeters = clean.expectedDistanceMeters,
            )
        val engine = engine()

        engine.replay(track)
        val tracking = engine.finish((track.durationMs / 1_000) * second, FinishReason.USER)

        assertTrue(tracking.segments.none { it.kind == TrackSegmentKind.STOPPED_EXCLUDED })
        assertEquals(tracking.elapsedMs, tracking.movingMs)
    }

    @Test
    fun `빠름이 10초 이어지면 빠름 진동, 범위로 돌아와 10초 머물면 범위 안 진동을 낸다`() {
        val track = load(ReplayStream.SPRINT_THEN_EASY)
        val engine = engine()
        val haptics = mutableListOf<Pair<Int, WearHaptic>>()

        engine.replay(track) { s, result -> result.haptic?.let { haptics += s to it } }

        assertEquals(WearHaptic.FAST, haptics.first().second)
        assertTrue(haptics.any { it.second == WearHaptic.IN_RANGE && it.first > 120 })
    }

    @Test
    fun `시간 축 목표를 채우면 그 시각을 남기고 완료로 끝낸다`() {
        val start =
            TrackingStarts.stage(
                Goal(Axis.DURATION, durationMs = 60_000L),
                RunKind.MAINTENANCE,
                startedAt,
                WatchScenarios.RUN_ID,
                TrackingStarts.TARGET_PACE,
                RunMode.WATCH,
                emptyList(),
            )
        val track = load(ReplayStream.TRACK_400M_5LAPS)
        val engine = engine(prep(start))
        var reachedAt: Int? = null

        engine.replay(track, toSecond = 120) { s, result -> if (result.goalReached) reachedAt = s }
        val tracking = engine.finish(120 * second, FinishReason.USER)

        assertEquals(60, reachedAt)
        assertEquals(true, tracking.completed)
        assertEquals(true, tracking.durationGoalAchieved)
        assertNotNull(tracking.goalCompletedAt)
    }

    @Test
    fun `강제 종료 뒤 마지막 중간 저장 지점부터 이어 가고 공백은 이동 시간에 넣지 않는다`() {
        val track = load(ReplayStream.TRACK_400M_5LAPS)
        val first = engine()
        first.replay(track, toSecond = 120)
        val checkpoint = first.checkpoint(120 * second)
        val saved = first.current()

        // 5분 뒤 다시 켰다. 단조 시각은 0에서 다시 시작한다.
        val resumeNanos = 7 * second
        val restored = WearRunEngine(prep(), startedAt, resumeNanos, restored = WearRunEngine.Restored(saved, checkpoint, resumeNanos))
        // 시간 축 연속 이동은 중간 저장까지 쌓인 값으로 돌아오고, 재개 시각을 받으면 공백만큼 끊긴다.
        val goalMs = 25 * 60_000L
        assertEquals(goalMs - checkpoint.currentContinuousMs, restored.snapshot.remainingMs)
        restored.markResumedAt(checkpoint.at.plus(Duration.ofMinutes(5)))
        assertEquals(goalMs, restored.snapshot.remainingMs)
        restored.replay(track, fromSecond = 121, toSecond = 180, nanosOffset = resumeNanos - 120 * second)
        val tracking = restored.finish(180 * second + resumeNanos - 120 * second, FinishReason.USER)

        assertTrue(tracking.distanceMeters > checkpoint.distanceMeters + 100)
        assertEquals(checkpoint.elapsedMs + 60_000, tracking.elapsedMs - Duration.ofMinutes(5).toMillis())
        assertTrue(tracking.movingMs <= checkpoint.movingMs + 60_000)
        assertEquals(1, tracking.segments.count { it.kind == TrackSegmentKind.APP_GAP })
        assertEquals(tracking.splits.map { it.index }, tracking.splits.map { it.index }.distinct())
        assertFalse(tracking.pauses.any { it.endedAt == null })
    }

    @Test
    fun `별도 심박과 케이던스는 어느 순서로 와도 화면과 기록에 함께 남는다`() {
        for (heartRateFirst in listOf(true, false)) {
            val engine = engine()
            engine.onSample(WearSensorSample(0, null, 170.0, trusted = true))
            engine.tick(0)
            val heartRate = WearSensorSample(4 * second, 150, null, trusted = true)
            val cadence = WearSensorSample(5 * second, null, 176.0, trusted = true)
            val events = if (heartRateFirst) listOf(heartRate, cadence) else listOf(cadence, heartRate)
            events.forEach(engine::onSample)
            engine.tick(5 * second)

            assertEquals(150, engine.snapshot.heartRateBpm)
            assertEquals(176.0, engine.snapshot.cadenceSpm)
            assertEquals(
                startedAt.plusSeconds(4),
                engine
                    .current()
                    .heartRateSamples!!
                    .single()
                    .at,
            )
            assertEquals(
                176.0,
                engine
                    .current()
                    .cadenceSamples
                    .single()
                    .spm,
            )
        }
    }

    @Test
    fun `tick 사이에 심박이 여러 번 와도 최신 측정값 하나만 한 번 저장한다`() {
        val engine = engine()
        engine.onSample(WearSensorSample(3 * second, 152, null, trusted = true))
        engine.onSample(WearSensorSample(second, 150, null, trusted = true))
        val untrusted = WearSensorSample(2 * second, 250, null, trusted = false)
        engine.onSample(untrusted)
        engine.onSample(untrusted)
        engine.onSample(WearSensorSample(3 * second, null, 176.0, trusted = true))
        engine.tick(3 * second)
        engine.onSample(untrusted)
        engine.tick(4 * second)

        val recorded = engine.current().heartRateSamples!!
        assertEquals(listOf(152), recorded.map { it.bpm })
        assertEquals(listOf(startedAt.plusSeconds(3)), recorded.map { it.at })
        assertEquals(listOf(true), recorded.map { it.trusted })
        assertEquals(152, engine.snapshot.heartRateBpm)
    }

    @Test
    fun `각 센서의 최신 측정 시각으로 화면 값의 만료를 따로 판단한다`() {
        val engine = engine()
        engine.onSample(WearSensorSample(0, 150, 170.0, trusted = true))
        engine.tick(0)
        engine.onSample(WearSensorSample(4 * second, null, 176.0, trusted = true))
        engine.tick(6 * second)
        assertNull(engine.snapshot.heartRateBpm)
        assertEquals(176.0, engine.snapshot.cadenceSpm)

        engine.onSample(WearSensorSample(9 * second, 152, null, trusted = true))
        engine.tick(10 * second)
        assertEquals(152, engine.snapshot.heartRateBpm)
        assertNull(engine.snapshot.cadenceSpm)
        assertEquals(listOf(150, 152), engine.current().heartRateSamples!!.map { it.bpm })
    }

    @Test
    fun `과거 이벤트를 나중에 받아도 최신 화면 값이 되돌아가지 않는다`() {
        val engine = engine()
        engine.onSample(WearSensorSample(5 * second, 152, 176.0, trusted = true))
        engine.onSample(WearSensorSample(second, 150, 170.0, trusted = true))
        engine.tick(5 * second)
        assertEquals(152, engine.snapshot.heartRateBpm)
        assertEquals(176.0, engine.snapshot.cadenceSpm)
        assertEquals(listOf(152), engine.current().heartRateSamples!!.map { it.bpm })
    }

    @Test
    fun `미래 심박은 해당 시각에 저장하고 30초 넘게 늦은 심박은 제외한다`() {
        val engine = engine()
        engine.onSample(WearSensorSample(10 * second, 150, null, trusted = true))
        engine.tick(5 * second)
        assertNull(engine.snapshot.heartRateBpm)
        assertTrue(engine.current().heartRateSamples!!.isEmpty())
        engine.tick(10 * second)
        assertEquals(150, engine.snapshot.heartRateBpm)
        assertEquals(1, engine.current().heartRateSamples!!.size)

        engine.onSample(WearSensorSample(11 * second, 152, null, trusted = true))
        engine.tick(42 * second)
        assertNull(engine.snapshot.heartRateBpm)
        assertEquals(listOf(150), engine.current().heartRateSamples!!.map { it.bpm })
    }

    @Test
    fun `다음 tick 전에 종료해도 마지막 심박을 저장한다`() {
        val engine = engine()
        engine.tick(second)
        engine.onSample(WearSensorSample(second + second / 2, 150, null, trusted = false))

        val tracking = engine.finish(2 * second, FinishReason.USER)

        assertEquals(150, tracking.heartRateSamples!!.single().bpm)
        assertEquals(startedAt.plusMillis(1_500), tracking.heartRateSamples!!.single().at)
        assertFalse(tracking.heartRateSamples!!.single().trusted)
    }
}
