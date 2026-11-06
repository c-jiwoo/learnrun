package com.learnrun.core.domain.stage

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import kotlin.math.ln

/** 004 T148: T149 구현 전에 세계 기록 기준(FR-010, research §13·§17)과 공유 VDOT golden case를 고정한다. */
class WorldRecordLimitTest {
    private val config = StageRuleConfig.DEFAULT
    private val limit = WorldRecordLimit(config)

    @TestFactory
    fun `공유 golden VDOT 케이스의 점수와 역산 값이 일치한다`(): List<DynamicTest> =
        GoldenCases.loadSection("vdotCases").map { case ->
            DynamicTest.dynamicTest("${case.id}: ${case.description}") {
                val results = case.expected.getValue("results").jsonArray
                assertEquals(case.inputEvents.size, results.size, "${case.id}: inputEvents와 results 개수")
                case.inputEvents.forEachIndexed { index, event ->
                    val expected = results[index].jsonPrimitive.double
                    val tolerance = event.number("tolerance")
                    when (val type = event.text("type")) {
                        "vdot" -> {
                            assertEquals(expected, Vdot.of(event.number("distanceMeters"), event.number("durationMs")), tolerance)
                        }

                        "distanceForVdot" -> {
                            val vdot = event.number("vdot")
                            val durationMs = event.number("durationMs")
                            val distance = Vdot.distanceMeters(vdot, durationMs)
                            assertEquals(expected, distance, tolerance)
                            assertEquals(vdot, Vdot.of(distance, durationMs), config.tolerance)
                        }

                        "durationForVdot" -> {
                            val vdot = event.number("vdot")
                            val distanceMeters = event.number("distanceMeters")
                            val durationMs = Vdot.durationMs(vdot, distanceMeters)
                            assertEquals(expected, durationMs, tolerance)
                            assertEquals(vdot, Vdot.of(distanceMeters, durationMs), config.tolerance)
                        }

                        else -> {
                            error("${case.id}: 지원하지 않는 VDOT 이벤트 $type")
                        }
                    }
                }
            }
        }

    @TestFactory
    fun `공유 golden 세계 기록 케이스의 한계와 범위 판단이 일치한다`(): List<DynamicTest> =
        GoldenCases.loadSection("worldRecordCases").map { case ->
            DynamicTest.dynamicTest("${case.id}: ${case.description}") {
                val results = case.expected.getValue("results").jsonArray
                assertEquals(case.inputEvents.size, results.size, "${case.id}: inputEvents와 results 개수")
                case.inputEvents.forEachIndexed { index, event ->
                    val expected = results[index].jsonPrimitive
                    val path = "${case.id}[$index]"
                    when (val type = event.text("type")) {
                        "minRecordMs" -> {
                            val actual = limit.minRecordMs(event.number("distanceMeters"))
                            assertEquals(expected.double, actual, event.number("tolerance"), path)
                        }

                        "maxDistanceMeters" -> {
                            val actual = limit.maxDistanceMeters(event.getValue("durationMs").jsonPrimitive.long)
                            assertEquals(expected.double, actual, event.number("tolerance"), path)
                        }

                        "recordInRange" -> {
                            val actual =
                                limit.isRecordInRange(
                                    distanceMeters = event.number("distanceMeters"),
                                    recordMs = event.getValue("recordMs").jsonPrimitive.long,
                                )
                            assertEquals(expected.boolean, actual, path)
                        }

                        "distanceInRange" -> {
                            val actual =
                                limit.isDistanceInRange(
                                    durationMs = event.getValue("durationMs").jsonPrimitive.long,
                                    distanceMeters = event.number("distanceMeters"),
                                )
                            assertEquals(expected.boolean, actual, path)
                        }

                        else -> {
                            error("${case.id}: 지원하지 않는 세계 기록 이벤트 $type")
                        }
                    }
                }
            }
        }

    @Test
    fun `표준 거리에서는 research 17 기록이 그대로 한계다`() {
        val expected =
            listOf(
                1_500.0 to 206_000L,
                3_000.0 to 437_550L,
                5_000.0 to 755_360L,
                10_000.0 to 1_571_000L,
                21_097.5 to 3_402_000L,
                42_195.0 to 7_235_000L,
            )

        assertEquals(expected, config.worldRecords.map { it.distanceMeters to it.recordMs })
        expected.forEach { (distance, recordMs) ->
            assertEquals(recordMs.toDouble(), limit.minRecordMs(distance), "${distance}m")
        }
    }

    @Test
    fun `사이 거리는 양옆 표준 거리 VDOT를 log 거리로 선형 보간한 점수의 예상 기록이다`() {
        val v5000 = Vdot.of(5_000.0, 755_360.0)
        val v10000 = Vdot.of(10_000.0, 1_571_000.0)
        val weight = (ln(7_500.0) - ln(5_000.0)) / (ln(10_000.0) - ln(5_000.0))
        val interpolated = v5000 + (v10000 - v5000) * weight

        assertEquals(interpolated, limit.vdotLimit(7_500.0), config.tolerance)
        assertEquals(Vdot.durationMs(interpolated, 7_500.0), limit.minRecordMs(7_500.0), 1e-6)
    }

    @Test
    fun `1500m 미만은 1500m 기록의 VDOT, 마라톤 초과는 마라톤 기록의 VDOT를 쓴다`() {
        val v1500 = Vdot.of(1_500.0, 206_000.0)
        val vMarathon = Vdot.of(42_195.0, 7_235_000.0)

        assertEquals(v1500, limit.vdotLimit(1_000.0), config.tolerance)
        assertEquals(v1500, limit.vdotLimit(100.0), config.tolerance)
        assertEquals(vMarathon, limit.vdotLimit(50_000.0), config.tolerance)
        assertEquals(Vdot.durationMs(v1500, 1_000.0), limit.minRecordMs(1_000.0), 1e-6)
        assertEquals(Vdot.durationMs(vMarathon, 50_000.0), limit.minRecordMs(50_000.0), 1e-6)
    }

    @Test
    fun `시간 고정의 목표 거리 한계는 한계 기록이 고정 시간과 같아지는 거리다`() {
        listOf(180_000L, 206_000L, 1_800_000L, 7_200_000L).forEach { durationMs ->
            val distance = limit.maxDistanceMeters(durationMs)

            assertEquals(durationMs.toDouble(), limit.minRecordMs(distance), 1e-3, "${durationMs}ms")
        }
        assertEquals(1_500.0, limit.maxDistanceMeters(206_000L), 1e-6)
    }

    @Test
    fun `한계 기록과 같거나 빠른 목표 기록은 범위 밖이다`() {
        assertFalse(limit.isRecordInRange(5_000.0, 755_360L))
        assertFalse(limit.isRecordInRange(5_000.0, 700_000L))
        assertTrue(limit.isRecordInRange(5_000.0, 755_361L))
        assertTrue(limit.isRecordInRange(10_000.0, 4_559_000L))
    }

    @Test
    fun `한계 거리와 같거나 먼 목표 거리는 범위 밖이다`() {
        assertFalse(limit.isDistanceInRange(206_000L, 1_500.0))
        assertFalse(limit.isDistanceInRange(1_800_000L, 12_000.0))
        assertTrue(limit.isDistanceInRange(206_000L, 1_499.99))
        assertTrue(limit.isDistanceInRange(1_800_000L, 3_970.0))
    }

    @Test
    fun `한계는 거리가 길수록 느리고 시간이 길수록 멀다`() {
        val short = listOf(100.0, 1_000.0, 1_500.0, 2_000.0, 3_000.0, 7_500.0)
        val distances = short + listOf(10_000.0, 15_000.0, 21_097.5, 30_000.0, 42_195.0, 50_000.0)
        distances.zipWithNext().forEach { (shorter, longer) ->
            assertTrue(limit.minRecordMs(shorter) < limit.minRecordMs(longer), "$shorter < $longer")
        }
        val durations = listOf(60_000L, 600_000L, 1_800_000L, 3_600_000L, 7_200_000L)
        durations.zipWithNext().forEach { (shorter, longer) ->
            assertTrue(limit.maxDistanceMeters(shorter) < limit.maxDistanceMeters(longer), "$shorter < $longer")
        }
    }

    @Test
    fun `양수가 아닌 거리와 시간은 거절한다`() {
        assertThrows(IllegalArgumentException::class.java) { limit.minRecordMs(0.0) }
        assertThrows(IllegalArgumentException::class.java) { limit.minRecordMs(Double.NaN) }
        assertThrows(IllegalArgumentException::class.java) { limit.maxDistanceMeters(0L) }
    }

    private fun JsonObject.number(key: String): Double = getValue(key).jsonPrimitive.double

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content
}
