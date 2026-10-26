package com.learnrun.core.simulator.input

import com.learnrun.core.simulator.scenario.BatteryTarget
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.RunAction
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioFixtures
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.ScheduledEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T028: 입력 간격마다 위치·걸음·기압·워치 입력, null 누락과 0 구분, 측정·도착 시각 분리, 같은 시나리오·seed면 입력 digest 동일.
class InputGeneratorTest {
    private val base: Scenario = (ScenarioParser.parse(ScenarioFixtures.valid().toString()) as ScenarioParseResult.Valid).scenario

    private fun scenario(
        vararg events: ScheduledEvent,
        seed: Long = 1,
    ): Scenario =
        base.copy(
            seed = seed,
            endAtMs = 60_000,
            runner = base.runner.copy(fatigueCurve = base.runner.fatigueCurve.copy(enabled = false)),
            events = events.toList() + ScheduledEvent("finish", 60_000, 0, null, EventPayload.RunCommand(RunAction.FINISH)),
        )

    private fun generate(
        scenario: Scenario,
        watch: Boolean = false,
    ) = InputGenerator(scenario, watchEnabled = watch).generateAll()

    private fun List<InputTick>.channel(channel: InputChannel) = flatMap { it.envelopes }.filter { it.channel == channel }

    @Test
    fun `입력 간격마다 위치·걸음·기압과 워치 입력을 만든다`() {
        val ticks = generate(scenario(), watch = true)

        assertEquals((0L..60_000L step 1_000L).toList(), ticks.map { it.atMs })
        ticks.forEach { tick ->
            val channels = tick.envelopes.map { it.channel }
            assertTrue(
                channels.containsAll(listOf(InputChannel.LOCATION, InputChannel.STEPS, InputChannel.PRESSURE, InputChannel.WATCH)),
                "${tick.atMs}: $channels",
            )
        }
        // 첫 입력에서 배터리·바람 초기값을 한 번 내고, 바뀔 때만 다시 낸다.
        assertEquals(1, ticks.channel(InputChannel.PHONE_BATTERY).size)
        assertEquals(1, ticks.channel(InputChannel.WATCH_BATTERY).size)
        // sequence는 0부터 빠짐없이 늘어난다.
        val sequences = ticks.flatMap { it.envelopes }.map { it.sequence }
        assertEquals((0L until sequences.size).toList(), sequences)
    }

    @Test
    fun `워치를 쓰지 않으면 워치 입력을 만들지 않는다`() {
        val ticks = generate(scenario(), watch = false)

        assertTrue(ticks.channel(InputChannel.WATCH).isEmpty())
        assertTrue(ticks.channel(InputChannel.WATCH_BATTERY).isEmpty())
    }

    @Test
    fun `GPS 끊김 동안 위치는 null 누락이고 실제 코스 이동은 계속된다`() {
        val ticks = generate(scenario(ScheduledEvent("gps", 10_000, 0, 20_000, EventPayload.GpsOutage("gps"))))
        val locations = ticks.channel(InputChannel.LOCATION)

        val during = locations.filter { it.measuredAtMs in 10_000L until 30_000L }
        assertEquals(20, during.size)
        assertTrue(during.all { it.value == null && it.missingReason == "GPS_OUTAGE" })
        val before = locations.first { it.measuredAtMs == 9_000L }.value as InputValue.Location
        val after = locations.first { it.measuredAtMs == 30_000L }.value as InputValue.Location
        // 끊긴 21초 동안 정상 페이스(360초/km)로 약 58m 나아갔다.
        val movedLon = (after.lon - before.lon) * 111_320.0 * kotlin.math.cos(Math.toRadians(37.5))
        assertEquals(21 * 1_000.0 / 360.0, movedLon, 15.0)
        // 걸음은 끊김과 무관하게 계속 나온다.
        assertTrue(ticks.channel(InputChannel.STEPS).all { it.value != null })
    }

    @Test
    fun `멈춤의 걸음·케이던스 0은 누락이 아니라 0이다`() {
        val ticks =
            generate(
                scenario(ScheduledEvent("stop", 10_000, 0, null, EventPayload.MovementChange(Movement.STOP, null, null))),
                watch = true,
            )

        val steps = ticks.channel(InputChannel.STEPS).filter { it.measuredAtMs >= 10_000 }.map { (it.value as InputValue.Steps).totalSteps }
        assertEquals(1, steps.toSet().size)
        val watch = ticks.channel(InputChannel.WATCH).last()
        assertEquals(0.0, (watch.value as InputValue.Watch).cadenceSpm)
        assertNull(watch.missingReason)
    }

    @Test
    fun `워치 연결이 끊긴 동안 측정한 값은 재연결 때 측정 시각 그대로 도착한다`() {
        val ticks = generate(scenario(ScheduledEvent("w", 10_000, 0, 5_000, EventPayload.WatchDisconnect("w"))), watch = true)
        val watch = ticks.channel(InputChannel.WATCH)

        val delayed = watch.filter { it.measuredAtMs in 10_000L until 15_000L }
        assertEquals(5, delayed.size)
        assertTrue(delayed.all { it.arrivedAtMs == 15_000L && it.value != null })
        assertTrue(watch.filter { it.measuredAtMs !in 10_000L until 15_000L }.all { it.arrivedAtMs == it.measuredAtMs })
        // 재연결 시각에는 밀린 값이 먼저 오고 그 시각 값이 뒤에 온다.
        assertEquals(
            listOf(10_000L, 11_000L, 12_000L, 13_000L, 14_000L, 15_000L),
            watch
                .filter {
                    it.arrivedAtMs == 15_000L
                }.map { it.measuredAtMs },
        )
    }

    @Test
    fun `워치 방전 중에는 측정값이 없어 누락으로 남긴다`() {
        val ticks = generate(scenario(ScheduledEvent("dead", 10_000, 0, null, EventPayload.Battery(BatteryTarget.WATCH, 0))), watch = true)

        val after = ticks.channel(InputChannel.WATCH).filter { it.measuredAtMs >= 10_000 }
        assertTrue(after.all { it.value == null && it.missingReason == "WATCH_BATTERY_EMPTY" })
        assertEquals(0, (ticks.channel(InputChannel.WATCH_BATTERY).last().value as InputValue.Battery).percent)
    }

    @Test
    fun `fault로 지정한 값은 표시를 달고 공급한다`() {
        val ticks =
            generate(
                scenario(ScheduledEvent("hr", 5_000, 0, null, EventPayload.RunnerOverride(OverrideField.HEART_RATE, 260.0, fault = true))),
                watch = true,
            )

        val watch = ticks.channel(InputChannel.WATCH)
        assertTrue(watch.filter { it.measuredAtMs >= 5_000 }.all { it.fault && (it.value as InputValue.Watch).heartRateBpm == 260.0 })
        assertTrue(watch.filter { it.measuredAtMs < 5_000 }.none { it.fault })
    }

    @Test
    fun `이벤트는 입력 시각 사이라도 그 시각부터 이동에 반영한다`() {
        val stopAtHalf = generate(scenario(ScheduledEvent("stop", 10_500, 0, null, EventPayload.MovementChange(Movement.STOP, null, null))))
        val stopAtTick = generate(scenario(ScheduledEvent("stop", 10_000, 0, null, EventPayload.MovementChange(Movement.STOP, null, null))))

        val half = stopAtHalf.channel(InputChannel.LOCATION).last().value as InputValue.Location
        val whole = stopAtTick.channel(InputChannel.LOCATION).last().value as InputValue.Location
        val extraMeters = (half.lon - whole.lon) * 111_320.0 * kotlin.math.cos(Math.toRadians(37.5))
        assertEquals(0.5 * 1_000.0 / 360.0, extraMeters, 0.2)
    }

    @Test
    fun `같은 시나리오·seed면 입력 digest가 같고 seed가 다르면 다르다`() {
        val events = arrayOf(ScheduledEvent("gps", 10_000, 0, 5_000, EventPayload.GpsOutage("gps")))
        val first = InputGenerator.digest(generate(scenario(*events), watch = true).flatMap { it.envelopes })
        val second = InputGenerator.digest(generate(scenario(*events), watch = true).flatMap { it.envelopes })
        val otherSeed = InputGenerator.digest(generate(scenario(*events, seed = 2), watch = true).flatMap { it.envelopes })

        assertEquals(first, second)
        assertNotEquals(first, otherSeed)
        assertTrue(Regex("[0-9a-f]{64}").matches(first))
    }

    @Test
    fun `종료 명령은 처리한 이벤트로 넘기고 끝나면 더 만들지 않는다`() {
        val generator = InputGenerator(scenario(), watchEnabled = false)
        val ticks = generator.generateAll()

        val finish = ticks.last().occurrences.single()
        assertEquals(EventPayload.RunCommand(RunAction.FINISH), finish.event.payload)
        assertNull(generator.nextTickMs())
        assertNull(generator.step())
        assertNotNull(ticks.first().envelopes.firstOrNull { it.channel == InputChannel.WIND })
    }
}
