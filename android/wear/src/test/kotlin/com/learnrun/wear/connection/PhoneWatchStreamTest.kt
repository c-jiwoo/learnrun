package com.learnrun.wear.connection

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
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

/** 013 PHONE_WATCH 종료: 남은 샘플 전송이 메시지 큐를 막지 않고, 시간이 지나 멈춰도 받은 샘플은 버퍼에 남는다. */
class PhoneWatchStreamTest {
    @TempDir
    lateinit var dir: File

    private val firstRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000001"))
    private val secondRun = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000002"))
    private val client = FakeExerciseClient()
    private val sensor = client.newSensor().also { sensor -> client.onEnd = { sensor.onEnded() } }
    private val sent = mutableListOf<WatchMessage>()
    private var drained = 0

    // 앞 run의 packet은 Data Layer가 느린 것처럼 하나에 [packetDelayMs]씩 걸린다.
    private var packetDelayMs = 500L
    private val outbox =
        WearPhoneOutbox { message ->
            if (message is WatchLivePacket && message.runId == firstRun) delay(packetDelayMs)
            sent += message
        }
    private val buffer by lazy { BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)) }

    private fun TestScope.stream(drainTimeoutMs: Long = 10_000) =
        PhoneWatchStream(
            scope = backgroundScope,
            sender = WearLiveSender(WearRetrySender(outbox, buffer)),
            display = PhoneWatchDisplay { testScheduler.currentTime * 1_000_000 },
            drainTimeoutMs = drainTimeoutMs,
        )

    private fun samples(vararg seconds: Long) = seconds.map { WearSensorSample(it * 1_000_000_000, 150, null, true) }

    private fun List<WatchMessage>.seqs(run: Id) = filterIsInstance<WatchLivePacket>().filter { it.runId == run }.map { it.seq }

    @Test
    fun `종료 뒤 남은 전송을 기다리지 않고 새 run을 시작하며 앞 run의 남은 샘플도 끝까지 보낸다`() =
        runTest {
            val stream = stream()
            stream.start(firstRun, sensor.samples())
            sensor.start()
            sensor.emitSamples(samples(1, 2, 3, 4, 5))

            sensor.end()
            stream.finish { drained++ }
            stream.start(secondRun, sensor.samples())
            sensor.start()

            // 센서 종료(끝남 즉시 수신)와 새 시작이 앞 run의 2.5초 전송을 기다리지 않는다.
            assertTrue(testScheduler.currentTime < 1_000)
            assertEquals(secondRun, stream.streamingRun)
            assertTrue(stream.isBusy)
            // 남은 샘플을 보내는 동안 앞 run도 보내는 중으로 보여 재전송이 버퍼 전체를 다시 보내지 않는다.
            assertEquals(setOf(firstRun, secondRun), stream.sendingRuns)

            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(listOf(0L, 1L, 2L, 3L, 4L), sent.seqs(firstRun))
            assertEquals(1, drained)
            assertEquals(setOf(secondRun), stream.sendingRuns)
            // 새 run 샘플은 앞 run의 전송에 섞이지 않는다.
            sensor.emitSamples(samples(9))
            runCurrent()
            assertEquals(listOf(0L), sent.seqs(secondRun))
        }

    @Test
    fun `남은 샘플 전송이 시간을 넘겨 멈춰도 받은 샘플은 모두 재전송 버퍼에 남는다`() =
        runTest {
            packetDelayMs = 5_000
            val stream = stream(drainTimeoutMs = 1_000)
            stream.start(firstRun, sensor.samples())
            sensor.start()
            sensor.emitSamples(samples(1, 2, 3, 4, 5))

            sensor.end()
            stream.finish { drained++ }
            advanceTimeBy(1_500)
            runCurrent()

            // 전송은 하나도 못 끝냈지만 다섯 개 모두 버퍼에 있어 재전송([drained] 뒤 flush)이 보낸다.
            assertTrue(sent.seqs(firstRun).isEmpty())
            assertEquals(listOf(0L, 1L, 2L, 3L, 4L), buffer.pending().filter { it.runId == firstRun }.map { it.seq })
            assertEquals(1, drained)
        }
}
