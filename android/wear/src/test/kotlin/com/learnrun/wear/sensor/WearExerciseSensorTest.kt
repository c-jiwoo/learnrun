package com.learnrun.wear.sensor

import android.os.Bundle
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.data.BatchingMode
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseCapabilities
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseGoal
import androidx.health.services.client.data.ExerciseInfo
import androidx.health.services.client.data.ExerciseState
import androidx.health.services.client.data.ExerciseStateInfo
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseTypeConfig
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.WarmUpConfig
import com.google.common.util.concurrent.ListenableFuture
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
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** 013 PHONE_WATCH 센서 시작·종료 순서를 대역 운동 클라이언트로 본다. */
class WearExerciseSensorTest {
    @TempDir
    lateinit var dir: File

    private val runId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000385"))
    private val client = FakeExerciseClient()
    private val sensor =
        WearExerciseSensor(client) { standalone ->
            // ExerciseConfig.builder는 JVM 스텁에 없는 Bundle.EMPTY를 써서 생성자로 만든다.
            ExerciseConfig(ExerciseType.RUNNING, setOf(DataType.HEART_RATE_BPM), false, standalone, emptyList(), Bundle())
        }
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
            // 끝남 업데이트는 endExercise가 돌아온 뒤 마지막 묶음을 싣고 늦게 온다.
            client.endedLater = true

            val ending = async { sensor.end() }
            runCurrent()
            assertTrue(ending.isActive)
            assertTrue("clear" !in client.calls)

            advanceTimeBy(1_000)
            sensor.emitSamples(samples(4, 5))
            client.deliver(exerciseUpdate(ExerciseState.ENDED))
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
            client.endedLater = true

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
            val outbox = mutableListOf<WatchMessage>()
            val applier = WatchCommandApplier()
            val router = WearMessageRouter(applier, sensor, { outbox += it }, WearClockSync { 0 }, { 0 })

            router.onMessage(WatchRunCommand(runId, 1, WatchRunCommandType.START_MEASUREMENT))

            assertEquals(WatchCommandResult.REJECTED, outbox.filterIsInstance<WatchCommandAck>().single().result)
            // 다른 앱의 운동이거나 운동이 없으면 끝내지 않는다.
            assertEquals(listOf("start-failed", "info", "start-failed"), client.calls.filter { it != "clear" })
        }

    private fun samples(vararg seconds: Long) = seconds.map { WearSensorSample(it * 1_000_000_000, 150, null, true) }

    private companion object {
        // Health Services가 ExerciseUpdate 생성자를 Kotlin internal로 막아 두어 리플렉션으로 만든다.
        // 데이터 포인트는 JVM 스텁에서 만들 수 없어 상태만 싣는다. 샘플은 emitSamples로 넣는다.
        fun exerciseUpdate(state: ExerciseState): ExerciseUpdate =
            ExerciseUpdate::class.java
                .getConstructor(
                    DataPointContainer::class.java,
                    Set::class.java,
                    Set::class.java,
                    ExerciseStateInfo::class.java,
                    ExerciseConfig::class.java,
                    ExerciseUpdate.ActiveDurationCheckpoint::class.java,
                    Duration::class.java,
                    Instant::class.java,
                    Duration::class.java,
                    Set::class.java,
                ).newInstance(
                    DataPointContainer(emptyList()),
                    emptySet<Any>(),
                    emptySet<Any>(),
                    ExerciseStateInfo(state, 0),
                    null,
                    null,
                    Duration.ZERO,
                    null,
                    Duration.ZERO,
                    emptySet<Any>(),
                )
    }

    private class FakeExerciseClient : ExerciseClient {
        val calls = mutableListOf<String>()
        var callback: ExerciseUpdateCallback? = null
        var startFailures = 0
        var tracked = ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS
        var onFlush: () -> Unit = {}
        var endedLater = false

        fun deliver(update: ExerciseUpdate) {
            callback?.onExerciseUpdateReceived(update)
        }

        override fun prepareExerciseAsync(configuration: WarmUpConfig): ListenableFuture<Void> = done()

        override fun startExerciseAsync(configuration: ExerciseConfig): ListenableFuture<Void> {
            if (startFailures > 0) {
                startFailures--
                calls += "start-failed"
                return failed(IllegalStateException("exercise in progress"))
            }
            calls += "start"
            return done()
        }

        override fun pauseExerciseAsync(): ListenableFuture<Void> = done()

        override fun resumeExerciseAsync(): ListenableFuture<Void> = done()

        override fun endExerciseAsync(): ListenableFuture<Void> {
            calls += "end"
            if (!endedLater) {
                callback?.onExerciseUpdateReceived(exerciseUpdate(ExerciseState.ENDED))
            }
            return done()
        }

        override fun flushAsync(): ListenableFuture<Void> {
            calls += "flush"
            onFlush()
            return done()
        }

        override fun markLapAsync(): ListenableFuture<Void> = done()

        override fun getCurrentExerciseInfoAsync(): ListenableFuture<ExerciseInfo> {
            calls += "info"
            return Immediate(ExerciseInfo(tracked, ExerciseType.RUNNING))
        }

        override fun setUpdateCallback(callback: ExerciseUpdateCallback) {
            this.callback = callback
        }

        override fun setUpdateCallback(
            executor: Executor,
            callback: ExerciseUpdateCallback,
        ) {
            this.callback = callback
        }

        override fun clearUpdateCallbackAsync(callback: ExerciseUpdateCallback): ListenableFuture<Void> {
            calls += "clear"
            if (this.callback === callback) this.callback = null
            return done()
        }

        override fun addGoalToActiveExerciseAsync(exerciseGoal: ExerciseGoal<*>): ListenableFuture<Void> = done()

        override fun removeGoalFromActiveExerciseAsync(exerciseGoal: ExerciseGoal<*>): ListenableFuture<Void> = done()

        override fun overrideAutoPauseAndResumeForActiveExerciseAsync(enabled: Boolean): ListenableFuture<Void> = done()

        override fun overrideBatchingModesForActiveExerciseAsync(batchingMode: Set<BatchingMode>): ListenableFuture<Void> = done()

        // 조회 실패면 센서가 배치 주기 요청 없이 시작한다.
        override fun getCapabilitiesAsync(): ListenableFuture<ExerciseCapabilities> = failed(UnsupportedOperationException())

        override fun updateExerciseTypeConfigAsync(exerciseTypeConfig: ExerciseTypeConfig): ListenableFuture<Void> = done()

        @Suppress("UNCHECKED_CAST")
        private fun done(): ListenableFuture<Void> = Immediate<Void?>(null) as ListenableFuture<Void>

        private fun <T> failed(error: Exception): ListenableFuture<T> = Immediate(null, error)
    }

    private class Immediate<T>(
        private val value: T?,
        private val error: Exception? = null,
    ) : ListenableFuture<T> {
        override fun addListener(
            listener: Runnable,
            executor: Executor,
        ) = executor.execute(listener)

        override fun cancel(mayInterruptIfRunning: Boolean) = false

        override fun isCancelled() = false

        override fun isDone() = true

        @Suppress("UNCHECKED_CAST")
        override fun get(): T {
            if (error != null) throw ExecutionException(error)
            return value as T
        }

        override fun get(
            timeout: Long,
            unit: TimeUnit,
        ): T = get()
    }
}
