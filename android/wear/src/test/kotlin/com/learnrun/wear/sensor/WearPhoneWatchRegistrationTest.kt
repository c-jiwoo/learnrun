package com.learnrun.wear.sensor

import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.LocationAvailability
import com.google.common.util.concurrent.ListenableFuture
import com.learnrun.wear.connection.WearStartException
import com.learnrun.wear.connection.WearStartFailure
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** 콜백 등록 확인 전에는 운동 시작 요청을 진행하지 않는다. Health Services는 좁은 대역으로 대체한다. */
class WearPhoneWatchRegistrationTest {
    @Test
    fun `GPS 준비 취소는 실패 상태를 만들지 않고 콜백을 정리한다`() =
        runTest {
            prepareFuture = PendingFuture()
            val preparing = async { sensor.prepare() }
            runCurrent()
            preparing.cancel()
            preparing.join()
            assertTrue(preparing.isCancelled)
            assertEquals(WearGpsState.SEARCHING, sensor.gpsState.value)
            assertEquals(1, clears)
        }

    @Test
    fun `GPS 준비 등록 실패는 탐색 중이 아닌 실패로 남는다`() =
        runTest {
            registrationError = IllegalStateException("registration failed")
            assertTrue(runCatching { sensor.prepare() }.isFailure)
            assertEquals(WearGpsState.FAILED, sensor.gpsState.value)
            callbacks.last().onAvailabilityChanged(DataType.LOCATION, LocationAvailability.ACQUIRED_UNTETHERED)
            assertEquals(WearGpsState.FAILED, sensor.gpsState.value)
        }

    @Test
    fun `GPS 재준비 뒤 이전 콜백의 늦은 가용 이벤트는 무시한다`() =
        runTest {
            sensor.prepare()
            val old = callbacks.last()
            sensor.prepare()
            old.onAvailabilityChanged(DataType.LOCATION, LocationAvailability.ACQUIRED_UNTETHERED)
            assertEquals(WearGpsState.SEARCHING, sensor.gpsState.value)
            callbacks.last().onAvailabilityChanged(DataType.LOCATION, LocationAvailability.ACQUIRED_UNTETHERED)
            assertEquals(WearGpsState.READY, sensor.gpsState.value)
        }

    @Test
    fun `위치 기능이 꺼졌으면 GPS 콜백을 등록하지 않는다`() =
        runTest {
            val disabled = WearExerciseSensor(client) { false }
            assertTrue(runCatching { disabled.prepare() }.isFailure)
            assertEquals(WearGpsState.LOCATION_OFF, disabled.gpsState.value)
            assertTrue(callbacks.isEmpty())
        }

    @Test
    fun `GPS 준비 요청 무응답은 제한 시간 뒤 실패로 정리한다`() =
        runTest {
            prepareFuture = PendingFuture()
            assertTrue(runCatching { sensor.prepare() }.isFailure)
            assertEquals(WearGpsState.FAILED, sensor.gpsState.value)
            assertEquals(1, clears)
        }

    private var registrationError: Throwable? = null
    private var acknowledge = true
    private var capabilityRequests = 0
    private var clears = 0
    private var clearFuture: ListenableFuture<Void?>? = null
    private var prepareFuture: ListenableFuture<Void?>? = null
    private var ends = 0
    private val callbacks = mutableListOf<ExerciseUpdateCallback>()
    private val clearedCallbacks = mutableListOf<ExerciseUpdateCallback>()
    private val client =
        Proxy.newProxyInstance(ExerciseClient::class.java.classLoader, arrayOf(ExerciseClient::class.java)) { _, method, args ->
            when (method.name) {
                "setUpdateCallback" -> {
                    val callback = args!!.last() as ExerciseUpdateCallback
                    callbacks += callback
                    val failure = registrationError
                    if (failure != null) {
                        callback.onRegistrationFailed(failure)
                    } else if (acknowledge) {
                        callback.onRegistered()
                    }
                    null
                }

                "getCapabilitiesAsync" -> {
                    capabilityRequests++
                    error("capability request failed")
                }

                "clearUpdateCallbackAsync" -> {
                    clears++
                    clearedCallbacks += args!![0] as ExerciseUpdateCallback
                    clearFuture ?: CompletedFuture()
                }

                "prepareExerciseAsync" -> {
                    prepareFuture ?: CompletedFuture()
                }

                "endExerciseAsync" -> {
                    ends++
                    CompletedFuture()
                }

                else -> {
                    error("예상하지 않은 호출: ${method.name}")
                }
            }
        } as ExerciseClient
    private val sensor = WearExerciseSensor(client)

    private suspend fun failure(): Exception {
        try {
            sensor.start()
        } catch (error: Exception) {
            return error
        }
        error("시작이 실패해야 한다")
    }

    @Test
    fun `등록 거절은 측정 요청 전 실패로 반환하고 콜백을 정리한다`() =
        runTest {
            registrationError = IllegalStateException("registration failed")
            assertEquals(WearStartFailure.CALLBACK_REGISTRATION, (failure() as WearStartException).stage)
            assertEquals(0, capabilityRequests)
            assertEquals(1, clears)
        }

    @Test
    fun `등록 권한 오류는 일반 센서 오류와 구분한다`() =
        runTest {
            registrationError = SecurityException("permission denied")
            assertEquals(WearStartFailure.PERMISSION, (failure() as WearStartException).stage)
            assertEquals(0, capabilityRequests)
        }

    @Test
    fun `등록 응답이 없으면 기다리기만 하지 않고 실패로 반환한다`() =
        runTest {
            acknowledge = false
            assertEquals(WearStartFailure.CALLBACK_REGISTRATION, (failure() as WearStartException).stage)
            assertEquals(0, capabilityRequests)
            assertEquals(1, clears)
        }

    @Test
    fun `등록이 확인되면 운동 요청으로 진행하고 다음 시도는 이전 등록 실패를 재사용하지 않는다`() =
        runTest {
            registrationError = IllegalStateException()
            failure()
            registrationError = null
            val error = failure()
            assertFalse(error is WearStartException)
            assertEquals(1, capabilityRequests)
            assertEquals(2, clears)
        }

    @Test
    fun `이전 요청의 늦은 등록 응답을 현재 요청의 성공으로 오판하지 않는다`() =
        runTest {
            acknowledge = false
            failure()
            val old = callbacks.last()
            val next = async { failure() }
            runCurrent()
            old.onRegistered()
            runCurrent()
            assertEquals(0, capabilityRequests)
            callbacks.last().onRegistrationFailed(IllegalStateException("new registration failed"))
            assertEquals(WearStartFailure.CALLBACK_REGISTRATION, (next.await() as WearStartException).stage)
        }

    @Test
    fun `시작 취소 뒤 콜백 해제가 끝나기 전에는 다음 시작을 등록하지 않는다`() =
        runTest {
            acknowledge = false
            val cleared = PendingFuture()
            clearFuture = cleared
            val first = async { failure() }
            runCurrent()
            val registered = callbacks.single()
            first.cancel()
            val next = async { failure() }
            runCurrent()
            assertSame(registered, clearedCallbacks.single())
            assertEquals(1, callbacks.size)
            assertFalse(next.isCompleted)

            clearFuture = null
            cleared.complete()
            runCurrent()
            assertTrue(first.isCancelled)
            assertEquals(2, callbacks.size)
            callbacks.last().onRegistrationFailed(IllegalStateException("retry failed"))
            assertEquals(WearStartFailure.CALLBACK_REGISTRATION, (next.await() as WearStartException).stage)
            assertSame(callbacks.last(), clearedCallbacks.last())
        }

    @Test
    fun `WATCH 준비를 취소한 뒤 이전 콜백 해제가 끝나야 PHONE_WATCH를 등록한다`() =
        runTest {
            prepareFuture = PendingFuture()
            val cleared = PendingFuture()
            clearFuture = cleared
            val preparing = async { sensor.prepare() }
            runCurrent()
            val registered = callbacks.single()
            preparing.cancel()
            val next = async { failure() }
            runCurrent()
            assertSame(registered, clearedCallbacks.single())
            assertEquals(1, callbacks.size)
            assertEquals(0, capabilityRequests)

            clearFuture = null
            cleared.complete()
            next.await()
            assertTrue(preparing.isCancelled)
            assertEquals(2, callbacks.size)
            assertEquals(1, capabilityRequests)
            assertSame(callbacks.last(), clearedCallbacks.last())
        }

    @Test
    fun `종료는 진행 중인 시작과 콜백 정리가 끝날 때까지 기다린다`() =
        runTest {
            acknowledge = false
            val starting = async { failure() }
            runCurrent()
            val ending = async { sensor.end() }
            runCurrent()
            assertEquals(0, ends)
            callbacks.single().onRegistrationFailed(IllegalStateException("failed"))
            starting.await()
            ending.await()
            assertEquals(1, ends)
            assertEquals(1, clears)
            assertSame(callbacks.single(), clearedCallbacks.single())
        }

    @Test
    fun `해제 시간 초과 뒤에는 이전 콜백을 다시 해제한 뒤 재시도한다`() =
        runTest {
            registrationError = IllegalStateException("registration failed")
            clearFuture = PendingFuture()
            val error = failure()
            assertEquals(WearStartFailure.CALLBACK_REGISTRATION, (error as WearStartException).stage)
            assertTrue(error.suppressed.single() is IllegalStateException)
            val registered = callbacks.single()

            clearFuture = null
            registrationError = null
            assertFalse(failure() is WearStartException)
            assertEquals(2, callbacks.size)
            assertSame(registered, clearedCallbacks[0])
            assertSame(registered, clearedCallbacks[1])
            assertSame(callbacks.last(), clearedCallbacks[2])
        }

    private class PendingFuture : ListenableFuture<Void?> {
        private val result = CompletableFuture<Void?>()

        fun complete() {
            result.complete(null)
        }

        override fun addListener(
            listener: Runnable,
            executor: Executor,
        ) {
            result.whenComplete { _, _ -> executor.execute(listener) }
        }

        override fun cancel(mayInterruptIfRunning: Boolean) = result.cancel(mayInterruptIfRunning)

        override fun isCancelled() = result.isCancelled

        override fun isDone() = result.isDone

        override fun get(): Void? = result.get()

        override fun get(
            timeout: Long,
            unit: TimeUnit,
        ): Void? = result.get(timeout, unit)
    }

    private class CompletedFuture : ListenableFuture<Void?> {
        override fun addListener(
            listener: Runnable,
            executor: Executor,
        ) = executor.execute(listener)

        override fun cancel(mayInterruptIfRunning: Boolean) = false

        override fun isCancelled() = false

        override fun isDone() = true

        override fun get(): Void? = null

        override fun get(
            timeout: Long,
            unit: TimeUnit,
        ): Void? = null
    }
}
