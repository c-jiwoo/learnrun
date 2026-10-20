package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.FinishReason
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
 * T082(엔진 부분): 6시간(21,600점)을 fake clock으로 재생해 엔진 힙이 상한(초안 64MB) 안에 있고 종료 tracking이 001 규칙을 지킨다.
 * Room 중간 저장 p95·증가량·outbox payload 크기는 001 appendTracking 전체 다시 쓰기 문제(tasks.md 다른 spec 연동)가 풀린 뒤
 * 실기기·에뮬레이터에서 잰다. 그래서 여기서는 저장소를 메모리 fake로 둔다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LongRunReplayTest {
    @Test
    fun `6시간 기록을 재생해도 엔진 힙이 64MB 안이고 종료 기록이 온전하다`() =
        runTest(UnconfinedTestDispatcher()) {
            val track = TrackReplaySource.load(ReplayStream.LONG_RUN_6H)
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val runtime = Runtime.getRuntime()
            System.gc()
            val before = runtime.totalMemory() - runtime.freeMemory()
            h.engine.begin()

            h.replay(track)
            System.gc()
            val grown = (runtime.totalMemory() - runtime.freeMemory()) - before
            h.engine.finish(FinishReason.USER)

            assertTrue(grown < 64L * 1024 * 1024, "엔진 힙 증가 ${grown / 1024 / 1024}MB")
            val tracking = h.store.finished.single()
            // 재생은 시작(0초) 다음 초부터 넣으므로 21,600점 중 21,599점이다.
            assertEquals(21_599, tracking.routePoints.size)
            assertEquals(track.expectedDistanceMeters, tracking.distanceMeters, track.expectedDistanceMeters * 0.01)
            // 10초마다 한 번 중간 저장한다(6시간 2,160회 안팎).
            assertTrue(h.store.checkpoints.size in 2_150..2_200, "중간 저장 ${h.store.checkpoints.size}회")
            // 중간 저장은 추가분만 담는다. 한 번에 넘기는 경로 점은 10개 안팎이다.
            assertTrue(
                h.store.checkpoints
                    .mapNotNull { it.second?.routePoints?.size }
                    .max() <= 12,
            )
        }
}
