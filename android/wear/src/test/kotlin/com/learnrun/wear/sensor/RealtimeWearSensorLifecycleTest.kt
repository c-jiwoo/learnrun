package com.learnrun.wear.sensor

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 직접 센서 수집은 운동 세션과 같이 시작·중지하며, 이전 세션의 늦은 이벤트를 보내지 않는다. */
class RealtimeWearSensorLifecycleTest {
    private val client = FakeExerciseClient()
    private val direct = FakeRealtimeSensors()
    private val sensor = WearExerciseSensor(client, startOverride = { client.start() }, realtimeSensors = direct)

    @Test
    fun `직접 수집 지표는 중복 전송하지 않고 미지원 지표만 기존 경로로 받는다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            val received = mutableListOf<WearSensorSample>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) { sensor.samples().collect { received += it } }
            sensor.start()
            val heart = WearSensorSample(1, 120, null, true)
            val cadence = WearSensorSample(2, null, 160.0, true)
            direct.emit(heart)
            sensor.emitHealthSamples(listOf(heart, cadence))
            sensor.end()
            collector.join()
            assertEquals(listOf(heart, cadence), received)
        }

    @Test
    fun `시작 일시정지 재개 종료에 맞춰 직접 센서를 정리한다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            sensor.start()
            sensor.pause()
            sensor.resume()
            sensor.end()
            assertEquals(listOf("start", "stop", "start", "stop"), direct.calls)
        }

    @Test
    fun `운동 시작 실패 때 직접 센서를 남기지 않는다`() =
        runTest {
            client.startFailures = 1
            assertTrue(runCatching { sensor.start() }.isFailure)
            assertEquals(listOf("start", "stop"), direct.calls)
        }

    @Test
    fun `직접 센서 등록 일부 실패를 정리하고 Health Services로 측정을 시작한다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            direct.fail = true
            val received = mutableListOf<WearSensorSample>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) { sensor.samples().collect { received += it } }

            sensor.start()
            assertEquals(listOf("start", "stop"), direct.calls)
            assertTrue("start" in client.calls)
            val heart = WearSensorSample(1, 120, null, true)
            sensor.emitHealthSamples(listOf(heart))
            sensor.end()
            collector.join()
            assertEquals(listOf(heart), received)
        }

    @Test
    fun `직접 수집 재개가 실패해도 Health Services의 새 심박을 바로 받는다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            val received = mutableListOf<WearSensorSample>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) { sensor.samples().collect { received += it } }
            sensor.start()
            val first = WearSensorSample(1, 120, null, true)
            direct.emit(first)
            sensor.pause()
            direct.fail = true

            sensor.resume()
            val second = WearSensorSample(2, 121, null, true)
            sensor.emitHealthSamples(listOf(second))
            sensor.end()
            collector.join()
            assertEquals(listOf(first, second), received)
        }

    @Test
    fun `Health Services 일시정지가 실패해도 직접 센서를 정리하고 실패를 전달한다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            sensor.start()
            client.pauseError = IllegalStateException("pause failed")

            assertTrue(runCatching { sensor.pause() }.isFailure)
            assertEquals(listOf("start", "stop"), direct.calls)
            sensor.end()
        }

    @Test
    fun `Health Services 재개가 실패하면 새로 시작한 직접 센서도 정리한다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            sensor.start()
            sensor.pause()
            client.resumeError = IllegalStateException("resume failed")

            assertTrue(runCatching { sensor.resume() }.isFailure)
            assertEquals(listOf("start", "stop", "start", "stop"), direct.calls)
            sensor.end()
        }

    @Test
    fun `직접 센서 시작 취소는 Health Services로 삼키지 않고 전달한다`() =
        runTest {
            direct.startError = CancellationException("cancelled")

            val failure = runCatching { sensor.start() }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            assertTrue("stop" in direct.calls)
            assertTrue("start" !in client.calls)
        }

    @Test
    fun `보조 센서 정리가 실패해도 Health Services 시작과 종료를 막지 않는다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            direct.fail = true
            direct.stopError = IllegalStateException("cleanup failed")

            sensor.start()
            assertTrue("start" in client.calls)
            sensor.end()
            assertTrue("end" in client.calls)
        }

    @Test
    fun `이전 운동의 직접 센서 이벤트를 다음 운동에 보내지 않는다`() =
        runTest {
            client.onEnd = { sensor.onEnded() }
            sensor.start()
            val oldEmit = direct.emit
            sensor.end()
            val received = mutableListOf<WearSensorSample>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) { sensor.samples().collect { received += it } }
            sensor.start()
            val sample = WearSensorSample(1, 120, null, true)
            oldEmit(sample)
            direct.emit(sample)
            sensor.end()
            collector.join()
            assertEquals(listOf(sample), received)
        }

    private class FakeRealtimeSensors : RealtimeSensorSource {
        val calls = mutableListOf<String>()
        var fail = false
        var startError: Exception? = null
        var stopError: Exception? = null
        lateinit var emit: (WearSensorSample) -> Unit

        override fun start(emit: (WearSensorSample) -> Unit) {
            calls += "start"
            this.emit = emit
            startError?.let { throw it }
            check(!fail)
        }

        override fun stop() {
            calls += "stop"
            stopError?.let { throw it }
        }
    }
}
