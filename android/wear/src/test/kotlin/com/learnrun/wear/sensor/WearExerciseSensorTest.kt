package com.learnrun.wear.sensor

import androidx.health.services.client.data.ExerciseState
import androidx.health.services.client.data.ExerciseTrackedStatus
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.watch.WatchCommandAck
import com.learnrun.core.domain.watch.WatchCommandApplier
import com.learnrun.core.domain.watch.WatchCommandResult
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchMessage
import com.learnrun.core.domain.watch.WatchRunCommand
import com.learnrun.core.domain.watch.WatchRunCommandType
import com.learnrun.wear.connection.WearClockSync
import com.learnrun.wear.connection.WearLiveSender
import com.learnrun.wear.connection.WearMessageRouter
import com.learnrun.wear.connection.WearRetrySender
import com.learnrun.wear.storage.BufferedWatchSampleStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.UUID

/** 013 PHONE_WATCH 센서 시작·종료 순서를 대역 운동 클라이언트로 본다. */
class WearExerciseSensorTest {
    @TempDir
    lateinit var dir: File

    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000385"))
    private val client = FakeExerciseClient()
    private val sensor = client.newSensor()
    private val sent = mutableListOf<WatchMessage>()

    private fun sender() =
        WearLiveSender(
            WearRetrySender(
                { sent += it },
                BufferedWatchSampleStore(File(dir, BufferedWatchSampleStore.FILE_NAME)),
            ),
        )

    @Test
    fun `종료 때 밀린 값과 끝남 뒤에 온 마지막 묶음까지 보내고 그 뒤에 콜백을 뗀다`() =
        runTest {
            val stream = launch(start = CoroutineStart.UNDISPATCHED) { sender().stream(runId, sensor.samples()) }
            sensor.start()
            sensor.emitSamples(samples(1))
            // flush가 밀린 값을 내보낸다.
            client.onFlush = { sensor.emitSamples(samples(2, 3)) }

            val ending = async { sensor.end() }
            runCurrent()
            // 끝남 업데이트는 endExercise가 돌아온 뒤 마지막 묶음을 싣고 늦게 온다. 그때까지 콜백을 떼지 않는다.
            assertTrue(ending.isActive)
            assertTrue("clear" !in client.calls)

            advanceTimeBy(1_000)
            sensor.emitSamples(samples(4, 5))
            sensor.onEnded()
            ending.await()
            stream.join()

            assertEquals(listOf(0L, 1L, 2L, 3L, 4L), sent.filterIsInstance<WatchLivePacket>().map { it.seq })
            assertEquals(listOf("start", "flush", "end", "clear"), client.calls)
        }

    @Test
    fun `끝남 업데이트가 오지 않아도 정해진 시간 뒤 콜백을 떼고 송신을 끝낸다`() =
        runTest {
            val stream = launch(start = CoroutineStart.UNDISPATCHED) { sender().stream(runId, sensor.samples()) }
            sensor.start()

            sensor.end()
            stream.join()

            assertEquals(listOf("start", "flush", "end", "clear"), client.calls)
        }

    @Test
    fun `시작이 한 번 실패하면 남은 우리 운동을 끝내고 다시 시작해 적용으로 답한다`() =
        runTest {
            client.startFailures = 1
            client.tracked = ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
            val outbox = mutableListOf<WatchMessage>()
            val router = WearMessageRouter(WatchCommandApplier(), sensor, { outbox += it }, WearClockSync { 0 }, { 0 })

            router.onMessage(WatchRunCommand(runId, 1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(WatchCommandResult.APPLIED, outbox.filterIsInstance<WatchCommandAck>().single().result)
            assertEquals(listOf("start-failed", "info", "end", "start"), client.calls.filter { it != "clear" })
        }

    @Test
    fun `다시 시작해도 실패하면 거절로 답한다`() =
        runTest {
            client.startFailures = 2
            client.tracked = ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
            val outbox = mutableListOf<WatchMessage>()
            val router = WearMessageRouter(WatchCommandApplier(), sensor, { outbox += it }, WearClockSync { 0 }, { 0 })

            router.onMessage(WatchRunCommand(runId, 1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(WatchCommandResult.REJECTED, outbox.filterIsInstance<WatchCommandAck>().single().result)
            assertEquals(listOf("start-failed", "info", "end", "start-failed"), client.calls.filter { it != "clear" })
        }

    @Test
    fun `다른 앱의 운동이거나 운동이 없으면 끝내지 않고 다시 시도하지 않는다`() =
        runTest {
            client.startFailures = 1
            val outbox = mutableListOf<WatchMessage>()
            val router = WearMessageRouter(WatchCommandApplier(), sensor, { outbox += it }, WearClockSync { 0 }, { 0 })

            router.onMessage(WatchRunCommand(runId, 1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(WatchCommandResult.REJECTED, outbox.filterIsInstance<WatchCommandAck>().single().result)
            assertEquals(listOf("start-failed", "info"), client.calls.filter { it != "clear" })
        }

    @Test
    fun `우리 운동이 진행 중이면 시작이 실패해도 그 운동을 끝내지 않는다`() =
        runTest {
            client.tracked = ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
            sensor.start()
            client.startFailures = 1

            val failed = runCatching { sensor.startStandalone() }

            assertTrue(failed.isFailure)
            // 진행 중인 휴대폰+워치 운동을 끝내지 않고 다시 시도하지도 않는다.
            assertEquals(listOf("start", "start-failed"), client.calls.filter { it != "clear" })
        }

    @Test
    fun `Health Services가 응답하지 않아도 종료는 메시지 큐 안에서 5초 안에 끝난다`() =
        runTest {
            sensor.start()
            client.hangFlush = true
            client.hangClear = true
            val before = testScheduler.currentTime

            sensor.end()

            assertTrue(testScheduler.currentTime - before <= 5_000, "종료 대기 ${testScheduler.currentTime - before}ms")
            assertEquals(listOf("start", "flush", "end", "clear"), client.calls)
        }

    @Test
    fun `끝남(ENDED)만 종료 신호로 보고 끝나는 중(ENDING)은 기다린다`() {
        assertTrue(isEndSignal(ExerciseState.ENDED))
        assertFalse(isEndSignal(ExerciseState.ENDING))
        assertFalse(isEndSignal(ExerciseState.ACTIVE))
    }

    @Test
    fun `끝 표시를 놓쳐도 앞 운동 구독자는 다음 운동 샘플을 받지 않고 끝난다`() =
        runTest {
            val received = mutableListOf<WearSensorSample>()
            val old = launch(start = CoroutineStart.UNDISPATCHED) { sensor.samples().collect { received += it } }
            sensor.start()
            sensor.emitSamples(samples(1))
            // 끝 표시 없이 다음 운동이 시작됐다.
            sensor.start()
            sensor.emitSamples(samples(2))
            runCurrent()

            old.join()
            assertEquals(samples(1), received)
        }

    @Test
    fun `등록하자마자 들어온 남은 운동 값은 버리고 다시 시작한 운동 값만 이번 측정으로 낸다`() =
        runTest {
            val received = mutableListOf<WearSensorSample>()
            val subscriber = launch(start = CoroutineStart.UNDISPATCHED) { sensor.samples().collect { received += it } }
            client.tracked = ExerciseTrackedStatus.OWNED_EXERCISE_IN_PROGRESS
            client.startFailures = 1
            // 이전 프로세스가 남긴 운동의 값이 콜백을 다는 즉시 들어온다.
            client.onRegister = { sensor.emitSamples(samples(1, 2)) }

            sensor.start()
            client.onRegister = {}
            sensor.emitSamples(samples(10, 11))
            client.onEnd = { sensor.onEnded() }
            sensor.end()
            subscriber.join()

            assertEquals(samples(10, 11), received)
            assertEquals(listOf("start-failed", "info", "end", "start", "flush", "end"), client.calls.filter { it != "clear" })
        }

    @Test
    fun `시작을 요청하기 전에 찍힌 샘플은 내지 않는다`() =
        runTest {
            val timed = client.newSensor(nowNanos = { 5_000_000_000 })
            val received = mutableListOf<WearSensorSample>()
            val subscriber = launch(start = CoroutineStart.UNDISPATCHED) { timed.samples().collect { received += it } }
            timed.start()
            timed.emitSamples(samples(3, 6))
            client.onEnd = { timed.onEnded() }
            timed.end()
            subscriber.join()

            assertEquals(samples(6), received)
        }

    @Test
    fun `종료 요청이 응답하지 않아도 종료는 5초 안에 끝난다`() =
        runTest {
            sensor.start()
            client.hangEnd = true
            val before = testScheduler.currentTime

            sensor.end()

            assertTrue(testScheduler.currentTime - before <= 5_000, "종료 대기 ${testScheduler.currentTime - before}ms")
        }

    private fun samples(vararg seconds: Long) = seconds.map { WearSensorSample(it * 1_000_000_000, 150, null, true) }
}
