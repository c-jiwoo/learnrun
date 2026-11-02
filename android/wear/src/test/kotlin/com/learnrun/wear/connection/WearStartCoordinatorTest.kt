package com.learnrun.wear.connection

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 시작 성공·거절·시간 초과·취소의 자원 소유권과 원인 분류를 검증한다. */
class WearStartCoordinatorTest {
    private val calls = mutableListOf<String>()
    private var failure: WearStartFailure? = null
    private var prepareError: Exception? = null
    private var acquiredPrepareError: Exception? = null
    private var serviceError: Exception? = null
    private var sensorError: Exception? = null
    private var cleanupError: Exception? = null
    private var hangSensors = false
    private val coordinator =
        WearStartCoordinator(
            prepare = { onAcquired ->
                calls += "prepare"
                prepareError?.let { throw it }
                onAcquired()
                acquiredPrepareError?.let { throw it }
            },
            startForeground = {
                calls += "service"
                serviceError?.let { throw it }
            },
            startSensors = {
                calls += "sensors"
                sensorError?.let { throw it }
                if (hangSensors) awaitCancellation()
            },
            cleanup = {
                calls += "cleanup"
                cleanupError?.let { throw it }
            },
            onFailure = { failure = it },
        )

    private suspend fun startFailure(): Exception {
        try {
            coordinator.start()
        } catch (error: Exception) {
            return error
        }
        error("시작이 실패해야 한다")
    }

    @Test
    fun `서비스 승격 후 센서를 시작하고 성공한 자원은 정리하지 않는다`() =
        runTest {
            coordinator.start()
            assertEquals(listOf("prepare", "service", "sensors"), calls)
            assertEquals(null, failure)
        }

    @Test
    fun `권한이나 기존 측정 때문에 준비가 거절되면 다른 측정 자원은 정리하지 않는다`() =
        runTest {
            for ((error, expected) in listOf(
                SecurityException() to WearStartFailure.PERMISSION,
                IllegalStateException() to WearStartFailure.PREPARATION,
            )) {
                calls.clear()
                prepareError = error
                startFailure()
                assertEquals(expected, failure)
                assertEquals(listOf("prepare"), calls)
            }
        }

    @Test
    fun `서비스 실패는 센서를 시작하지 않고 부분 자원을 정리한다`() =
        runTest {
            serviceError = IllegalStateException()
            startFailure()
            assertEquals(WearStartFailure.FOREGROUND_SERVICE, failure)
            assertEquals(listOf("prepare", "service", "cleanup"), calls)
        }

    @Test
    fun `준비 선점 뒤 실패하면 부분 자원을 정리하고 재시도를 허용한다`() =
        runTest {
            acquiredPrepareError = IllegalStateException("partial prepare")
            assertEquals("partial prepare", startFailure().message)
            assertEquals(WearStartFailure.PREPARATION, failure)
            assertEquals(listOf("prepare", "cleanup"), calls)
            acquiredPrepareError = null
            calls.clear()
            coordinator.start()
            assertEquals(listOf("prepare", "service", "sensors"), calls)
        }

    @Test
    fun `준비 선점 뒤 취소돼도 부분 자원을 정리한다`() =
        runTest {
            acquiredPrepareError = CancellationException("partial prepare cancelled")
            assertTrue(startFailure() is CancellationException)
            assertEquals(listOf("prepare", "cleanup"), calls)
            assertEquals(null, failure)
        }

    @Test
    fun `콜백 실패와 측정 요청 실패를 구분하고 자원을 정리한다`() =
        runTest {
            for ((error, expected) in listOf(
                WearStartException(WearStartFailure.CALLBACK_REGISTRATION, IllegalStateException()) to
                    WearStartFailure.CALLBACK_REGISTRATION,
                IllegalStateException() to WearStartFailure.SENSOR_START,
            )) {
                calls.clear()
                sensorError = error
                startFailure()
                assertEquals(expected, failure)
                assertEquals(listOf("prepare", "service", "sensors", "cleanup"), calls)
            }
        }

    @Test
    fun `센서 요청이 끝나지 않으면 시작 제한 시간 뒤 정리하고 실패를 알린다`() =
        runTest {
            hangSensors = true
            assertTrue(startFailure() is WearStartException)
            assertEquals(WearStartFailure.SENSOR_START, failure)
            assertEquals("cleanup", calls.last())
        }

    @Test
    fun `외부 취소는 정리하되 장치 실패로 표시하지 않는다`() =
        runTest {
            sensorError = CancellationException("cancelled")
            assertTrue(startFailure() is CancellationException)
            assertEquals("cleanup", calls.last())
            assertEquals(null, failure)
        }

    @Test
    fun `정리가 실패해도 최초 원인을 유지하고 다음 시도를 시작할 수 있다`() =
        runTest {
            sensorError = IllegalStateException("sensor")
            cleanupError = IllegalStateException("cleanup")
            assertEquals("sensor", startFailure().message)
            assertEquals(WearStartFailure.SENSOR_START, failure)
            sensorError = null
            cleanupError = null
            calls.clear()
            coordinator.start()
            assertEquals(listOf("prepare", "service", "sensors"), calls)
        }
}
