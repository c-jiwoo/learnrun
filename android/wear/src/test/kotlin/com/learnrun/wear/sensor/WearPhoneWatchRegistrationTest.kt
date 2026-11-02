package com.learnrun.wear.sensor

import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import com.google.common.util.concurrent.ListenableFuture
import com.learnrun.wear.connection.WearStartException
import com.learnrun.wear.connection.WearStartFailure
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/** 콜백 등록 확인 전에는 운동 시작 요청을 진행하지 않는다. Health Services는 좁은 대역으로 대체한다. */
class WearPhoneWatchRegistrationTest {
    private var registrationError: Throwable? = null
    private var acknowledge = true
    private var capabilityRequests = 0
    private var clears = 0
    private val callbacks = mutableListOf<ExerciseUpdateCallback>()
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
