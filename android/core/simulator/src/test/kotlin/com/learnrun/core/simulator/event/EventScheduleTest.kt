package com.learnrun.core.simulator.event

import com.learnrun.core.simulator.event.EventSchedule.Kind
import com.learnrun.core.simulator.scenario.BatteryTarget
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.RunAction
import com.learnrun.core.simulator.scenario.ScheduledEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T026: 예약 이벤트 순서, 겹친 GPS·워치 끊김은 마지막 구간 끝에서 복구, 워치 연결 끊김은 측정 지속·방전은 측정 중단.
class EventScheduleTest {
    private fun event(
        id: String,
        atMs: Long,
        payload: EventPayload,
        order: Int = 0,
        durationMs: Long? = null,
    ) = ScheduledEvent(id, atMs, order, durationMs, payload)

    @Test
    fun `이벤트는 시각과 order 순서로 꺼내고 같은 시각은 만료를 먼저 처리한다`() {
        val schedule =
            EventSchedule(
                listOf(
                    event("gps", 1_000, EventPayload.GpsOutage("gps"), durationMs = 1_000),
                    event("walk", 2_000, EventPayload.MovementChange(Movement.WALK, null, null), order = 1),
                    event("run", 2_000, EventPayload.MovementChange(Movement.RUN, null, null), order = 0),
                    event("finish", 3_000, EventPayload.RunCommand(RunAction.FINISH)),
                ),
            )

        val occurrences = schedule.advanceTo(3_000)

        assertEquals(
            listOf("gps" to Kind.STARTED, "gps" to Kind.EXPIRED, "run" to Kind.STARTED, "walk" to Kind.STARTED, "finish" to Kind.STARTED),
            occurrences.map { it.event.eventId to it.kind },
        )
        assertEquals(listOf(1_000L, 2_000L, 2_000L, 2_000L, 3_000L), occurrences.map { it.atMs })
    }

    @Test
    fun `목표 시각까지만 처리하고 나머지는 다음 진행에 처리한다`() {
        val schedule = EventSchedule(listOf(event("a", 1_000, EventPayload.GpsOutage("a"), durationMs = 5_000)))

        assertEquals(1, schedule.advanceTo(3_000).size)
        assertFalse(schedule.state.gpsAvailable)
        assertTrue(schedule.advanceTo(5_999).isEmpty())
        assertEquals(Kind.EXPIRED, schedule.advanceTo(6_000).single().kind)
        assertTrue(schedule.state.gpsAvailable)
    }

    @Test
    fun `겹친 GPS 끊김은 마지막 구간이 끝나야 복구한다`() {
        val schedule =
            EventSchedule(
                listOf(
                    event("g1", 1_000, EventPayload.GpsOutage("g1"), durationMs = 4_000),
                    event("g2", 3_000, EventPayload.GpsOutage("g2"), durationMs = 5_000),
                ),
            )

        schedule.advanceTo(5_000)
        assertEquals(setOf("g2"), schedule.state.gpsOutages)
        assertFalse(schedule.state.gpsAvailable)

        schedule.advanceTo(8_000)
        assertTrue(schedule.state.gpsAvailable)
    }

    @Test
    fun `OUTAGE_END는 지정한 구간만 일찍 끝내고 원래 만료는 다시 알리지 않는다`() {
        val schedule =
            EventSchedule(
                listOf(
                    event("w1", 1_000, EventPayload.WatchDisconnect("w1"), durationMs = 10_000),
                    event("w2", 2_000, EventPayload.WatchDisconnect("w2"), durationMs = 4_000),
                    event("end", 3_000, EventPayload.OutageEnd("w1")),
                ),
            )

        schedule.advanceTo(3_000)
        assertEquals(setOf("w2"), schedule.state.watchDisconnects)

        val later = schedule.advanceTo(20_000)
        assertEquals(listOf("w2" to Kind.EXPIRED), later.map { it.event.eventId to it.kind })
        assertTrue(schedule.state.watchConnected)
    }

    @Test
    fun `워치 연결 끊김은 측정을 이어 가고 워치 방전은 측정을 멈춘다`() {
        val schedule =
            EventSchedule(
                listOf(
                    event("w", 1_000, EventPayload.WatchDisconnect("w"), durationMs = 5_000),
                    event("dead", 10_000, EventPayload.Battery(BatteryTarget.WATCH, 0)),
                ),
            )

        schedule.advanceTo(2_000)
        assertFalse(schedule.state.watchConnected)
        assertTrue(schedule.state.watchMeasuring)

        schedule.advanceTo(10_000)
        assertTrue(schedule.state.watchConnected)
        assertFalse(schedule.state.watchMeasuring)
    }

    @Test
    fun `지속 시간이 있는 배터리 값은 끝나면 직전 값으로 돌아가고 겹치면 마지막 시작 값이 이긴다`() {
        val schedule =
            EventSchedule(
                listOf(
                    event("p50", 1_000, EventPayload.Battery(BatteryTarget.PHONE, 50)),
                    event("p15", 2_000, EventPayload.Battery(BatteryTarget.PHONE, 15), durationMs = 10_000),
                    event("p5", 4_000, EventPayload.Battery(BatteryTarget.PHONE, 5), durationMs = 2_000),
                ),
                initialPhoneBatteryPercent = 80,
            )

        assertEquals(80, schedule.state.phoneBatteryPercent)
        schedule.advanceTo(1_000)
        assertEquals(50, schedule.state.phoneBatteryPercent)
        schedule.advanceTo(4_000)
        assertEquals(5, schedule.state.phoneBatteryPercent)
        schedule.advanceTo(6_000)
        assertEquals(15, schedule.state.phoneBatteryPercent)
        schedule.advanceTo(12_000)
        assertEquals(50, schedule.state.phoneBatteryPercent)
        // 휴대폰 값은 워치 배터리와 따로다.
        assertEquals(100, schedule.state.watchBatteryPercent)
    }

    @Test
    fun `지속 시간 없는 배터리 값은 앞서 시작한 활성 값보다 우선한다`() {
        val schedule =
            EventSchedule(
                listOf(
                    event("low", 1_000, EventPayload.Battery(BatteryTarget.WATCH, 10), durationMs = 10_000),
                    event("set", 2_000, EventPayload.Battery(BatteryTarget.WATCH, 60)),
                ),
            )

        schedule.advanceTo(2_000)
        assertEquals(60, schedule.state.watchBatteryPercent)
        schedule.advanceTo(11_000)
        assertEquals(60, schedule.state.watchBatteryPercent)
    }

    @Test
    fun `실시간 조작은 같은 규칙으로 예약하고 지난 시각은 거절한다`() {
        val schedule = EventSchedule(emptyList())
        schedule.advanceTo(5_000)

        schedule.add(event("now", 5_000, EventPayload.GpsOutage("now"), durationMs = 1_000))
        assertEquals(1, schedule.advanceTo(5_000).size)
        assertThrows(
            IllegalArgumentException::class.java,
        ) { schedule.add(event("past", 4_999, EventPayload.GpsOutage("past"), durationMs = 1)) }
    }
}
