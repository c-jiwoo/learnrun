package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

/**
 * 중간 저장(Room 쓰기)이 suspend한 사이 같은 엔진 스레드에서 들어온 입력도 다음 저장에 빠짐없이, 한 번만 들어가야 한다.
 * 저장 뒤 목록 크기로 저장 지점을 옮기면 그 사이 쌓인 값이 빠지고, 복구한 엔진이 seq를 목록 크기로 매겨 저장된 seq와 겹친다
 * (007 T040 에뮬레이터 복구에서 종료가 `DUPLICATE tracking.routePoints`로 막혔다).
 *
 * 저장 중에는 위치·워치(케이던스·심박)·걸음·재생된 음성 로그가 함께 들어온다. 위치 점은 들어오는 즉시 목록에 붙어 수정 전 코드에서
 * 이 테스트가 실패한다. 케이던스·심박 표본은 1초 tick에서, 음성 로그는 저장 시작의 drain에서만 목록에 붙으므로 이 입력만으로는
 * 수정 전에도 빠지지 않는다. 그래도 같은 표시 규칙(patch를 만든 시점까지만 저장됨)을 쓰므로 빠짐·중복이 없는지 함께 본다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineCheckpointRaceTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    @Test
    fun `저장 중에 들어온 입력은 다음 중간 저장에 빠짐없이 한 번만 들어간다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(mode = RunMode.PHONE_WATCH), backgroundScope)
            val fixes = track.fixes.associateBy { it.elapsedRealtimeNanos / EngineHarness.SECOND }
            var injected = 0
            // 저장할 때마다 그 초와 다음 초 사이(0.5초 뒤) 입력이 저장 도중에 들어온다.
            h.store.duringCheckpoint = {
                val now = h.clock.elapsedRealtimeNanos()
                val half = now + EngineHarness.SECOND / 2
                val here = fixes[now / EngineHarness.SECOND]
                val next = fixes[now / EngineHarness.SECOND + 1]
                if (here != null && next != null) {
                    h.engine.onLocation(
                        here.copy(
                            elapsedRealtimeNanos = half,
                            latitude = (here.latitude + next.latitude) / 2,
                            longitude = (here.longitude + next.longitude) / 2,
                        ),
                    )
                    h.engine.onWatch(WatchLiveSample(half, WATCH_SPM, WATCH_BPM + injected % 5))
                    h.engine.onSteps(StepReading(half, 1_000.0 + injected))
                    h.voice.spokenLogs += voiceLog(h.clock.now(), injected)
                    injected += 1
                }
            }
            h.engine.begin()
            h.replay(track, toSecond = 120) { second ->
                h.engine.onWatch(WatchLiveSample(second * EngineHarness.SECOND, WATCH_SPM, WATCH_BPM))
            }
            h.store.duringCheckpoint = null
            assertEquals(DomainResult.Success(Unit), h.engine.finish(FinishReason.USER))

            assertTrue(injected >= 10, "저장 중 끼어든 입력 $injected")
            val patches = h.store.checkpoints.mapNotNull { it.second }
            val final = h.store.finished.single()
            assertSavedOnce("routePoints", patches.flatMap { p -> p.routePoints.map { it.seq } }, final.routePoints.map { it.seq })
            assertSavedOnce(
                "cadenceSamples",
                patches.flatMap { p -> p.cadenceSamples.map { it.seq } },
                final.cadenceSamples.map { it.seq },
            )
            assertSavedOnce(
                "heartRateSamples",
                patches.flatMap { p -> p.heartRateSamples.map { it.seq } },
                final.heartRateSamples.orEmpty().map { it.seq },
            )
            val savedLogs = patches.flatMap { it.voiceLogs }
            assertEquals(savedLogs.distinct(), savedLogs, "같은 음성 로그를 두 번 저장했다")
            assertEquals(final.voiceLogs.take(savedLogs.size), savedLogs, "중간 저장에서 빠진 음성 로그가 있다")
            assertTrue(savedLogs.size >= injected - 1, "저장된 음성 로그 ${savedLogs.size} / 끼어든 $injected")
            assertTrue(!final.heartRateSamples.isNullOrEmpty() && final.cadenceSamples.isNotEmpty(), "워치 표본이 없다")
        }

    /** 중간 저장에 넣은 seq가 중복 없이 종료 목록의 앞부분과 같아야 한다(빠진 seq 없음). */
    private fun assertSavedOnce(
        field: String,
        saved: List<Int>,
        all: List<Int>,
    ) {
        assertEquals(saved.distinct(), saved, "$field: 같은 값을 두 번 저장했다")
        assertEquals(all.take(saved.size), saved.sorted(), "$field: 중간 저장에서 빠진 값이 있다")
        assertEquals(all.indices.toList(), all, "$field: 종료 목록 seq가 0부터 이어지지 않는다")
    }

    private fun voiceLog(
        at: Instant,
        n: Int,
    ) = VoiceLog(at, TrackingPhrases.FAST, "로그 $n", null, false, TrackingRuleConfig.DEFAULT.version)

    private companion object {
        const val WATCH_SPM = 172.0
        const val WATCH_BPM = 150
    }
}
