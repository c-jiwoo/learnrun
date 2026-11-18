package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.LiveRoute
import com.learnrun.core.domain.tracking.LiveRoutePoint
import com.learnrun.core.domain.tracking.LiveRouteReader
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// T020: 1Hz 샘플 buffer 120을 넘기면 버린 개수를 SamplesDropped로 알린다.
@OptIn(ExperimentalCoroutinesApi::class)
class ActiveRunSessionHolderTest {
    private fun sample(second: Int) =
        RunSample(
            at = TrackReplaySource.DEFAULT_START.plusSeconds(second.toLong()),
            elapsedMs = second * 1_000L,
            movingMs = second * 1_000L,
            distanceMeters = second * 2.5,
            speedMps = 2.5,
            paceSecPerKm = 400.0,
            liveGap = null,
            cadenceSpm = null,
            cadenceSource = null,
            heartRateBpm = null,
            altitudeMeters = null,
            excluded = false,
            excludedReason = null,
            policyTag = null,
            paceState = null,
        )

    @Test
    fun `느린 구독자가 buffer를 채우면 넘친 샘플 수를 알린다`() =
        runTest(UnconfinedTestDispatcher()) {
            val holder = ActiveRunSessionHolder()
            val events = mutableListOf<RunEvent>()
            holder.events.onEach { events += it }.launchIn(backgroundScope)
            val gate = CompletableDeferred<Unit>()
            val received = mutableListOf<RunSample>()
            backgroundScope.launch {
                holder.samples.collect {
                    gate.await()
                    received += it
                }
            }

            // 구독자가 첫 샘플을 붙잡고 있는 동안 1 + 120개가 차고 나머지 5개는 버린다.
            repeat(126) { holder.emit(sample(it)) }
            gate.complete(Unit)
            runCurrent()
            holder.emit(sample(126))
            runCurrent()

            assertEquals(listOf(RunEvent.SamplesDropped(5)), events)
            assertEquals(122, received.size)
        }

    @Test
    fun `버린 샘플을 알리기 전에 달리기가 끝나도 버린 수를 알린다`() =
        runTest(UnconfinedTestDispatcher()) {
            val holder = ActiveRunSessionHolder()
            val events = mutableListOf<RunEvent>()
            holder.events.onEach { events += it }.launchIn(backgroundScope)
            val gate = CompletableDeferred<Unit>()
            backgroundScope.launch { holder.samples.collect { gate.await() } }

            repeat(126) { holder.emit(sample(it)) }
            holder.clear()

            assertEquals(listOf(RunEvent.SamplesDropped(5)), events)
        }

    // 017 T011: 지도 경로는 snapshot과 따로 최신 전체 경로를 들고 있고, 같은 holder를 두 창구로 읽는다.
    @Test
    fun `새 구독자는 최신 전체 경로를 받고 달리기가 끝나면 경로가 비워진다`() {
        val holder = ActiveRunSessionHolder()
        val runId = Id(UUID.fromString("00000000-0000-0000-0000-000000000017"))
        val point = LiveRoutePoint(37.5, 127.0, 5.0, 1_000L, null, null, weak = false)
        val reader: LiveRouteReader = holder
        val sessions: RunSessionReader = holder

        holder.publishRoute(LiveRoute.empty(runId))
        holder.publishRoute(LiveRoute.empty(runId).copy(points = listOf(point)))

        assertEquals(
            1,
            reader.liveRoute.value!!
                .points.size,
        )
        assertNull(sessions.snapshot.value)

        holder.clear()

        assertNull(reader.liveRoute.value)
    }

    // S15P31E104-440: 015 시뮬레이터 테스트 저장 공간 run은 끝나도 결과 화면으로 보내지 않는다. 다른 run은 그대로 보낸다.
    @Test
    fun `결과 화면으로 보내지 않기로 한 run은 끝나도 finishedRun에 내지 않는다`() {
        val holder = ActiveRunSessionHolder()
        val silent = Id(UUID.fromString("00000000-0000-4000-8000-000000000440"))
        val other = Id(UUID.fromString("00000000-0000-4000-8000-000000000441"))

        holder.suppressFinished(silent)
        holder.markFinished(silent)
        assertNull(holder.finishedRun.value)

        holder.markFinished(other)
        assertEquals(other, holder.finishedRun.value)
    }

    // 019 FR-013: 측정 run은 종료를 알릴 때 kind를 같이 남겨, snapshot이 비워진 뒤에도 측정 결과로 바로 보낼 수 있다.
    @Test
    fun `측정으로 알린 run은 결과로 보내기 전까지 측정 run으로 남는다`() {
        val holder = ActiveRunSessionHolder()
        val assessment = Id(UUID.fromString("00000000-0000-4000-8000-000000000019"))
        val maintenance = Id(UUID.fromString("00000000-0000-4000-8000-000000000020"))

        holder.markFinished(assessment, RunKind.ASSESSMENT)
        holder.markFinished(maintenance, RunKind.MAINTENANCE)

        assertTrue(holder.isFinishedAssessment(assessment))
        assertFalse(holder.isFinishedAssessment(maintenance))
        holder.consumeFinished(assessment)
        assertFalse(holder.isFinishedAssessment(assessment))
    }

    // 006 FR-044: 쉬는 시간 제한으로 끝나 저장하지 않은 run은 홈 안내를 "30초 넘게 멈춰 끝났어요"로 고를 수 있게 남긴다.
    @Test
    fun `쉬는 시간 제한으로 버린 run은 안내를 보내기 전까지 그 사실을 남긴다`() {
        val holder = ActiveRunSessionHolder()
        val rest = Id(UUID.fromString("00000000-0000-4000-8000-000000000044"))
        val user = Id(UUID.fromString("00000000-0000-4000-8000-000000000045"))

        holder.markDiscarded(rest, restTimeout = true)
        assertTrue(holder.isRestTimeoutDiscard(rest))
        holder.consumeDiscarded(rest)
        assertFalse(holder.isRestTimeoutDiscard(rest))

        holder.markDiscarded(user)
        assertEquals(user, holder.discardedRun.value)
        assertFalse(holder.isRestTimeoutDiscard(user))
    }
}
