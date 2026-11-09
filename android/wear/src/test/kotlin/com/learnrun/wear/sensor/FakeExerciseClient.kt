package com.learnrun.wear.sensor

import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.data.BatchingMode
import androidx.health.services.client.data.ExerciseCapabilities
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseGoal
import androidx.health.services.client.data.ExerciseInfo
import androidx.health.services.client.data.ExerciseTrackedStatus
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseTypeConfig
import androidx.health.services.client.data.WarmUpConfig
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * 대역 운동 클라이언트. 호출 순서를 [calls]에 남긴다.
 * Health Services 값 객체(ExerciseConfig·ExerciseUpdate·SampleDataPoint)는 JVM 스텁의 Bundle을 써서 만들 수 없다.
 * 그래서 시작은 [newSensor]가 넘기는 시작 대역으로, 샘플과 끝남은 센서의 emitSamples·onEnded로 넣는다.
 */
internal class FakeExerciseClient : ExerciseClient {
    val calls = mutableListOf<String>()
    var callback: ExerciseUpdateCallback? = null
    var startFailures = 0
    var pauseError: Exception? = null
    var resumeError: Exception? = null
    var tracked = ExerciseTrackedStatus.NO_EXERCISE_IN_PROGRESS
    var onFlush: () -> Unit = {}

    // endExercise가 불리면 부른다. 테스트가 센서의 끝남 알림을 바로 보낼지 정한다.
    var onEnd: () -> Unit = {}

    /** 센서가 운동 시작에 쓰는 대역. 실패할 횟수가 남았으면 예외를 던진다. */
    fun start() {
        if (startFailures > 0) {
            startFailures--
            calls += "start-failed"
            throw IllegalStateException("exercise in progress")
        }
        calls += "start"
    }

    // 콜백 등록 직후 부른다. 이전 프로세스가 남긴 운동의 값이 등록하자마자 들어오는 경우를 흉내 낸다.
    var onRegister: () -> Unit = {}

    // 참이면 종료 요청이 응답하지 않는다.
    var hangEnd = false

    fun newSensor(nowNanos: () -> Long = { 0L }): WearExerciseSensor =
        WearExerciseSensor(this, startOverride = { start() }, nowNanos = nowNanos)

    override fun prepareExerciseAsync(configuration: WarmUpConfig): ListenableFuture<Void> = done()

    override fun startExerciseAsync(configuration: ExerciseConfig): ListenableFuture<Void> = error("시작은 newSensor의 대역으로 한다")

    override fun pauseExerciseAsync(): ListenableFuture<Void> = Immediate<Void>(null, pauseError)

    override fun resumeExerciseAsync(): ListenableFuture<Void> = Immediate<Void>(null, resumeError)

    override fun endExerciseAsync(): ListenableFuture<Void> {
        calls += "end"
        if (hangEnd) return Never()
        onEnd()
        return done()
    }

    // 참이면 flush·콜백 해제가 끝나지 않는다(Health Services가 응답하지 않는 경우).
    var hangFlush = false
    var hangClear = false

    override fun flushAsync(): ListenableFuture<Void> {
        calls += "flush"
        onFlush()
        return if (hangFlush) Never() else done()
    }

    override fun markLapAsync(): ListenableFuture<Void> = done()

    override fun getCurrentExerciseInfoAsync(): ListenableFuture<ExerciseInfo> {
        calls += "info"
        return Immediate(ExerciseInfo(tracked, ExerciseType.RUNNING))
    }

    override fun setUpdateCallback(callback: ExerciseUpdateCallback) {
        this.callback = callback
        // 센서는 등록 확인(onRegistered)을 받은 뒤에만 운동을 시작한다.
        callback.onRegistered()
        onRegister()
    }

    override fun setUpdateCallback(
        executor: Executor,
        callback: ExerciseUpdateCallback,
    ) {
        this.callback = callback
        // 센서는 등록 확인(onRegistered)을 받은 뒤에만 운동을 시작한다.
        callback.onRegistered()
    }

    override fun clearUpdateCallbackAsync(callback: ExerciseUpdateCallback): ListenableFuture<Void> {
        calls += "clear"
        if (this.callback === callback) this.callback = null
        return if (hangClear) Never() else done()
    }

    override fun addGoalToActiveExerciseAsync(exerciseGoal: ExerciseGoal<*>): ListenableFuture<Void> = done()

    override fun removeGoalFromActiveExerciseAsync(exerciseGoal: ExerciseGoal<*>): ListenableFuture<Void> = done()

    override fun overrideAutoPauseAndResumeForActiveExerciseAsync(enabled: Boolean): ListenableFuture<Void> = done()

    override fun overrideBatchingModesForActiveExerciseAsync(batchingMode: Set<BatchingMode>): ListenableFuture<Void> = done()

    override fun getCapabilitiesAsync(): ListenableFuture<ExerciseCapabilities> = Immediate(null, UnsupportedOperationException())

    override fun updateExerciseTypeConfigAsync(exerciseTypeConfig: ExerciseTypeConfig): ListenableFuture<Void> = done()

    @Suppress("UNCHECKED_CAST")
    private fun done(): ListenableFuture<Void> = Immediate<Void?>(null) as ListenableFuture<Void>

    private class Never<T> : ListenableFuture<T> {
        override fun addListener(
            listener: Runnable,
            executor: Executor,
        ) = Unit

        override fun cancel(mayInterruptIfRunning: Boolean) = true

        override fun isCancelled() = false

        override fun isDone() = false

        override fun get(): T = error("끝나지 않는 future")

        override fun get(
            timeout: Long,
            unit: TimeUnit,
        ): T = get()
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
