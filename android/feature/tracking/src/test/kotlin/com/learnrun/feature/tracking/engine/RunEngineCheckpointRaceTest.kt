package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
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
 * 중간 저장(Room 쓰기)이 suspend한 사이 같은 엔진 스레드에서 들어온 위치 점도 다음 저장에 들어가야 한다.
 * 저장 뒤 목록 크기로 저장 지점을 옮기면 그 점이 빠지고, 복구한 엔진이 seq를 목록 크기로 매겨 저장된 seq와 겹친다
 * (007 T040 에뮬레이터 복구에서 종료가 `DUPLICATE tracking.routePoints`로 막혔다).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineCheckpointRaceTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    @Test
    fun `저장 중에 들어온 위치 점은 다음 중간 저장에 빠짐없이 들어간다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            val fixes = track.fixes.associateBy { it.elapsedRealtimeNanos / EngineHarness.SECOND }
            var injected = 0
            // 저장할 때마다 그 초와 다음 초 사이(0.5초 뒤) 위치가 저장 도중에 들어온다.
            h.store.duringCheckpoint = {
                val now = h.clock.elapsedRealtimeNanos()
                val here = fixes[now / EngineHarness.SECOND]
                val next = fixes[now / EngineHarness.SECOND + 1]
                if (here != null && next != null) {
                    h.engine.onLocation(
                        here.copy(
                            elapsedRealtimeNanos = now + EngineHarness.SECOND / 2,
                            latitude = (here.latitude + next.latitude) / 2,
                            longitude = (here.longitude + next.longitude) / 2,
                        ),
                    )
                    injected += 1
                }
            }
            h.engine.begin()
            h.replay(track, toSecond = 120)
            h.store.duringCheckpoint = null
            assertEquals(DomainResult.Success(Unit), h.engine.finish(FinishReason.USER))

            assertTrue(injected >= 10, "저장 중 끼어든 위치 $injected")
            val saved =
                h.store.checkpoints
                    .flatMap { it.second?.routePoints.orEmpty() }
                    .map { it.seq }
            val all =
                h.store.finished
                    .single()
                    .routePoints
                    .map { it.seq }
            assertEquals(saved.distinct(), saved, "같은 점을 두 번 저장했다")
            assertEquals(all.take(saved.size), saved.sorted(), "중간 저장에서 빠진 점이 있다")
        }
}
