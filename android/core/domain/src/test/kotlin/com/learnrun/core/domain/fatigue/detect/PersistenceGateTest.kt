package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.FatigueRuleSet
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class PersistenceGateTest {
    private val rules = FatigueRuleSet.DEFAULT
    private val start = Instant.parse("2026-10-20T06:00:00Z")
    private val tickMs = 5_000L

    private fun at(seconds: Long): Instant = start.plusSeconds(seconds)

    /** 5초 tick마다 [condition]을 넣고 나온 이벤트를 모은다. 이동 시간과 경과 시간이 같다고 본다. */
    private fun run(
        untilSeconds: Long,
        requiredMs: Long = rules.persistMs,
        gate: PersistenceGate = PersistenceGate(rules),
        condition: (Long) -> Boolean,
    ): List<PersistenceGate.Event> =
        (tickMs / 1_000..untilSeconds step tickMs / 1_000).mapNotNull { s ->
            gate.update(at(s), s * 1_000, condition(s), requiredMs)
        }

    @Test
    fun `참이 2분 이어지면 열고 startedAt은 참이 시작된 시각이다`() {
        val events = run(untilSeconds = 900) { it >= 600 }

        assertEquals(listOf(PersistenceGate.Event.Opened(at(600))), events)
    }

    @Test
    fun `2분이 안 되면 열지 않는다`() {
        val events = run(untilSeconds = 900) { it in 600..710 }

        assertTrue(events.isEmpty())
    }

    @Test
    fun `30초 이하로 거짓이 끼어도 이어진 것으로 본다`() {
        // 600~660 참, 665~690 거짓(30초), 695~ 참.
        val events = run(untilSeconds = 900) { it in 600..660 || it >= 695 }

        assertEquals(listOf(PersistenceGate.Event.Opened(at(600))), events)
    }

    @Test
    fun `30초보다 길게 거짓이면 처음부터 다시 센다`() {
        // 600~660 참, 665~700 거짓(35초), 705~ 참.
        val events = run(untilSeconds = 900) { it in 600..660 || it >= 705 }

        assertEquals(listOf(PersistenceGate.Event.Opened(at(705))), events)
    }

    @Test
    fun `30초 이하로만 참이었던 구간은 버린다`() {
        val events = run(untilSeconds = 900) { it in 600..630 }

        assertTrue(events.isEmpty())
    }

    @Test
    fun `연 뒤 60초 거짓이면 닫고 endedAt은 거짓이 시작된 시각이다`() {
        val events = run(untilSeconds = 1_200) { it in 600..900 }

        assertEquals(
            listOf(PersistenceGate.Event.Opened(at(600)), PersistenceGate.Event.Closed(at(600), at(905))),
            events,
        )
    }

    @Test
    fun `연 뒤 거짓 사이 30초 이하 참은 무시하고 닫는다`() {
        // 905부터 거짓, 925~945 참(25초), 다시 거짓. 거짓 시작은 905 그대로다.
        val events = run(untilSeconds = 1_200) { it in 600..900 || it in 925..945 }

        assertEquals(PersistenceGate.Event.Closed(at(600), at(905)), events.last())
    }

    @Test
    fun `연 뒤 거짓이 60초가 안 되고 다시 참이 이어지면 닫지 않는다`() {
        val gate = PersistenceGate(rules)
        val events = run(untilSeconds = 1_200, gate = gate) { it < 905 || it >= 940 }

        assertEquals(listOf(PersistenceGate.Event.Opened(at(5))), events)
        assertTrue(gate.isOpen)
    }

    @Test
    fun `달리기가 끝나면 열린 신호를 종료 시각으로 닫는다`() {
        val gate = PersistenceGate(rules)
        run(untilSeconds = 900, gate = gate) { it >= 600 }

        assertEquals(PersistenceGate.Event.Closed(at(600), at(1_000)), gate.close(at(1_000)))
        assertFalse(gate.isOpen)
    }

    @Test
    fun `민감 기준은 절반, GAP이 없으면 2배, 둘이 겹치면 2분이다`() {
        assertEquals(120_000L, PersistenceGate.fatigueRequiredMs(rules, sensitive = false, gapAvailable = true))
        assertEquals(60_000L, PersistenceGate.fatigueRequiredMs(rules, sensitive = true, gapAvailable = true))
        assertEquals(240_000L, PersistenceGate.fatigueRequiredMs(rules, sensitive = false, gapAvailable = false))
        assertEquals(120_000L, PersistenceGate.fatigueRequiredMs(rules, sensitive = true, gapAvailable = false))

        val sensitive = run(untilSeconds = 900, requiredMs = 60_000L) { it >= 600 }
        assertEquals(listOf(PersistenceGate.Event.Opened(at(600))), sensitive)
        val noGap = run(untilSeconds = 830, requiredMs = 240_000L) { it >= 600 }
        assertTrue(noGap.isEmpty())
    }

    // 019 R5: 006 이동 시간은 멈춘 동안 늘지 않는다. 멈춰 선 시간은 피로 조건의 지속 시간에 들어가지 않는다.
    @Test
    fun `멈춘 동안은 이동 시간이 그대로라 지속 시간을 채우지 않는다`() {
        val gate = PersistenceGate(rules)
        // 605~660초 달리며 참, 665~720초 멈춤(이동 시간 660초에 고정), 725초부터 다시 달리며 참.
        val events =
            (605L..900L step 5).mapNotNull { s ->
                val moving =
                    if (s <= 660) {
                        s
                    } else if (s <= 720) {
                        660
                    } else {
                        s - 60
                    }
                gate.update(at(s), moving * 1_000, true, rules.persistMs)?.let { s to it }
            }

        // 이동 시간으로 2분(605→725)을 채운 785초에 연다. 멈춘 시간까지 셌다면 725초에 열었다.
        assertEquals(listOf(785L to PersistenceGate.Event.Opened(at(605))), events)
    }
}
