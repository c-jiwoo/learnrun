package com.learnrun.wear.sensor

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
    fun `직접 센서 등록 일부 실패도 정리한다`() =
        runTest {
            direct.fail = true
            assertTrue(runCatching { sensor.start() }.isFailure)
            assertEquals(listOf("start", "stop"), direct.calls)
            assertTrue("start" !in client.calls)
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
        lateinit var emit: (WearSensorSample) -> Unit

        override fun start(emit: (WearSensorSample) -> Unit) {
            calls += "start"
            this.emit = emit
            check(!fail)
        }

        override fun stop() {
            calls += "stop"
        }
    }
}
