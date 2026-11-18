package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * T082(엔진 부분): 6시간(21,600점)을 fake clock으로 재생해 엔진 힙이 상한 안에 있고 종료 tracking이 001 규칙을 지킨다.
 * Room 중간 저장 p95·증가량·outbox payload 크기는 001 appendTracking 전체 다시 쓰기 문제(tasks.md 다른 spec 연동)가 풀린 뒤
 * 실기기·에뮬레이터에서 잰다. 그래서 여기서는 저장소를 메모리 fake로 둔다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LongRunReplayTest {
    @Test
    fun `6시간 기록을 재생해도 엔진 힙이 상한 안이고 종료 기록이 온전하다`() =
        runTest(UnconfinedTestDispatcher()) {
            val track = TrackReplaySource.load(ReplayStream.LONG_RUN_6H)
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope, policy = KeepRecordingStagePolicy)
            val before = usedHeapAfterGc()
            h.engine.begin()

            h.replay(track)

            // 시작 때 한 번, 그 뒤 10초마다 한 번 중간 저장한다.
            val seconds = track.durationMs / 1_000
            val interval = TrackingRuleConfig.DEFAULT.checkpointIntervalMs / 1_000
            assertEquals((1 + seconds / interval).toInt(), h.store.checkpoints.size)
            // 추가분만 넘기므로 중간 저장에 실린 점을 이어 붙이면 빠짐·중복 없이 전체 점이 된다.
            val savedSeqs = h.store.checkpoints.flatMap { (_, patch) -> patch?.routePoints.orEmpty().map { it.seq } }
            assertTrue(h.store.checkpoints.all { (_, patch) -> patch!!.routePoints.size <= interval })

            // 하네스와 fake 저장소가 붙잡은 기록은 엔진 몫이 아니라 빼고 잰다.
            h.store.checkpoints.clear()
            h.samples.clear()
            h.events.clear()
            h.voice.requests.clear()
            val grown = usedHeapAfterGc() - before
            h.engine.finish(FinishReason.USER)

            val tracking = h.store.finished.single()
            // 재생은 시작(0초) 다음 초부터 넣으므로 21,600점 중 21,599점이다.
            assertEquals(21_599, tracking.routePoints.size)
            assertEquals(tracking.routePoints.map { it.seq }, savedSeqs)
            assertEquals(track.expectedDistanceMeters, tracking.distanceMeters, track.expectedDistanceMeters * 0.01)
            assertTrue(grown < HEAP_LIMIT_BYTES, "엔진 힙 증가 ${grown / 1024}KB")
        }

    /** gc를 여러 번 돌려 사용량이 1MB 안으로 멈춘 값을 쓴다. System.gc()는 힌트라 한 번으로는 흔들린다. */
    private fun usedHeapAfterGc(): Long {
        val runtime = Runtime.getRuntime()
        var last = Long.MAX_VALUE
        repeat(GC_ROUNDS) {
            System.gc()
            val used = runtime.totalMemory() - runtime.freeMemory()
            if (kotlin.math.abs(last - used) < 1024 * 1024) return used
            last = used
        }
        return last
    }

    private companion object {
        const val GC_ROUNDS = 10

        // 6시간 재생에서 잰 증가량은 약 4MB(경로 점 21,599개를 엔진이 들고 있다). gc 시점 흔들림을 넉넉히 두고
        // 점마다 복사하는 회귀(수십 MB)는 잡히도록 tasks.md T082 초안 상한(64MB)보다 좁은 16MB로 둔다.
        const val HEAP_LIMIT_BYTES = 16L * 1024 * 1024
    }
}
