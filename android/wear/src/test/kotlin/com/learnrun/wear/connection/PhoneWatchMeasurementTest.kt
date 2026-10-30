package com.learnrun.wear.connection

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.wear.run.PhoneWatchDisplay
import com.learnrun.wear.sensor.FakeExerciseClient
import com.learnrun.wear.sensor.WearSensorSample
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

/** 013 휴대폰+워치 측정: 종료 뒤 남은 샘플 송신이 메시지 큐를 막지 않고, 워치만 기록 중에는 시작하지 않는다. */
class PhoneWatchMeasurementTest {
    @TempDir
    lateinit var dir: File

    private val firstRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000001"))
    private val secondRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000002"))
    private val applier = WatchCommandApplier()
    private val client = FakeExerciseClient()
    private val sensor = client.newSensor()
    private val sent = mutableListOf<WatchMessage>()
    private var standaloneRunning = false
    private val active = mutableListOf<Boolean>()

    // 앞 run의 packet은 Data Layer가 느린 것처럼 하나에 [packetDelayMs]씩 걸린다.
    private var packetDelayMs = 500L
    private val outbox =
        WearPhoneOutbox { message ->
            if (message is WatchLivePacket && message.runId == firstRun) delay(packetDelayMs)
            sent += message
        }
    private val buffer by lazy { BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)) }

    private fun TestScope.router(drainTimeoutMs: Long = 10_000): WearMessageRouter {
        val measurement =
            PhoneWatchMeasurement(
                sensor = sensor,
                currentRunId = { applier.runId },
                sender = WearLiveSender(WearRetrySender(outbox, buffer)),
                display = PhoneWatchDisplay { testScheduler.currentTime * 1_000_000 },
                scope = backgroundScope,
                standaloneRunning = { standaloneRunning },
                onActive = { active += it },
                drainTimeoutMs = drainTimeoutMs,
            )
        return WearMessageRouter(applier, measurement, outbox, WearClockSync { 0 }, { 0 })
    }

    @Test
    fun `남은 샘플 전송이 시간을 넘겨 멈춰도 받은 샘플은 모두 재전송 버퍼에 남는다`() =
        runTest {
            packetDelayMs = 5_000
            client.onEnd = { sensor.onEnded() }
            val router = router(drainTimeoutMs = 1_000)
            router.onMessage(WatchRunCommand(firstRun, 1, WatchRunCommandType.START_MEASUREMENT))
            sensor.emitSamples((1L..5L).map { WearSensorSample(it * 1_000_000_000, 150, null, true) })

            router.onMessage(WatchRunCommand(firstRun, 2, WatchRunCommandType.FINISH))
            advanceTimeBy(1_500)
            runCurrent()

            // 전송은 하나도 못 끝냈지만 다섯 개 모두 버퍼에 있어 재전송이 보낸다.
            assertTrue(sent.filterIsInstance<WatchLivePacket>().isEmpty())
            assertEquals(listOf(0L, 1L, 2L, 3L, 4L), buffer.pending().filter { it.runId == firstRun }.map { it.seq })
        }

    @Test
    fun `종료 직후 새 시작은 바로 적용하고 앞 run의 남은 샘플도 끝까지 보낸다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            val router = router()
            router.onMessage(WatchRunCommand(firstRun, 1, WatchRunCommandType.START_MEASUREMENT))
            sensor.emitSamples((1L..5L).map { WearSensorSample(it * 1_000_000_000, 150, null, true) })

            router.onMessage(WatchRunCommand(firstRun, 2, WatchRunCommandType.FINISH))
            router.onMessage(WatchRunCommand(secondRun, 1, WatchRunCommandType.START_MEASUREMENT))

            // 남은 샘플 송신(2.5초)을 기다리지 않고 새 시작에 답한다.
            assertTrue(testScheduler.currentTime < 1_000)
            val acks = sent.filterIsInstance<WatchCommandAck>()
            assertEquals(WatchCommandResult.APPLIED, acks.single { it.runId == secondRun }.result)

            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(
                listOf(0L, 1L, 2L, 3L, 4L),
                sent.filterIsInstance<WatchLivePacket>().filter { it.runId == firstRun }.map { it.seq },
            )
            // 새 run 샘플은 앞 run의 송신에 섞이지 않는다.
            sensor.emitSamples(listOf(WearSensorSample(9_000_000_000, 140, null, true)))
            runCurrent()
            assertEquals(listOf(0L), sent.filterIsInstance<WatchLivePacket>().filter { it.runId == secondRun }.map { it.seq })
            assertEquals(listOf(true, false, true), active)
        }

    @Test
    fun `워치만 기록 중이면 휴대폰+워치 시작을 거절하고 운동을 건드리지 않는다`() =
        runTest {
            standaloneRunning = true
            val router = router()

            router.onMessage(WatchRunCommand(firstRun, 1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(WatchCommandResult.REJECTED, sent.filterIsInstance<WatchCommandAck>().single().result)
            assertTrue(client.calls.isEmpty())
            assertTrue(active.isEmpty())
        }
}
