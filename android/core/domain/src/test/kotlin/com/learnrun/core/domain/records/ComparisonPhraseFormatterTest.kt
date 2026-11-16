package com.learnrun.core.domain.records

import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class ComparisonPhraseFormatterTest {
    @Test fun `PHRASE_EIFFEL and PHRASE_HALF use the draft acceptance phrases`() {
        assertEquals("에펠탑 높이의 9배를 달렸어요", phrase(3_000.0, "EIFFEL_TOWER").displayValue)
        assertEquals("제주 올레길 완주의 절반을 달렸어요", phrase(218_500.0, "JEJU_OLLE").displayValue)
    }

    @Test fun `PHRASE_TABLE_20 follows the quickstart candidate and rounding expectations`() {
        val cases =
            listOf(
                0.0,
                0.03,
                0.5,
                1.0,
                1.5,
                3.0,
                4.0,
                8.0,
                12.0,
                21.1,
                30.0,
                40.0,
                42.195,
                60.0,
                100.0,
                140.0,
                200.0,
                300.0,
                600.0,
                6_000.0,
            )
        val eiffelValues =
            listOf(
                "0%",
                "9%",
                "1.5",
                "3",
                "5",
                "9",
                "12",
                "24",
                "36",
                "64",
                "91",
                "121",
                "128",
                "182",
                "303",
                "424",
                "606",
                "909",
                "1818",
                "18182",
            )
        cases.zip(eiffelValues).forEachIndexed { index, (km, value) ->
            val expected = if (index < 2) "에펠탑 높이의 ${value}를 달렸어요" else "에펠탑 높이의 ${value}배를 달렸어요"
            assertEquals(expected, phrase(km * 1_000).displayValue)
        }
        cases.forEach { km ->
            val total = km * 1_000
            val selected = ComparisonPhraseFormatter.select(total, null, Random(11))
            if (total == 0.0) {
                assertTrue(selected.isEmpty())
            } else {
                val eligible = ComparisonTargetCatalog.targets.filter { it.distanceMeters in total / 10..total * 10 }
                val expected =
                    eligible.ifEmpty {
                        listOf(ComparisonTargetCatalog.targets.minBy { kotlin.math.abs(it.distanceMeters - total) })
                    }
                assertEquals(minOf(2, expected.size), selected.size)
                assertEquals(selected.size, selected.map { it.targetKey }.distinct().size)
                selected.forEach { actual ->
                    val target = expected.single { it.key == actual.targetKey }
                    assertEquals(total / target.distanceMeters, actual.ratio)
                    assertTrue(actual.displayValue.startsWith(target.name))
                }
            }
        }
        // FALLBACK_NEAREST: 표 최대 달까지 거리(384,400km)의 10배를 넘으면 가장 가까운 달 하나
        assertEquals("MOON", ComparisonPhraseFormatter.select(5_000_000_000.0, null, Random(11)).single().targetKey)
    }

    @Test fun `PHRASE rounding is half up across integer decimal and percent forms`() {
        assertEquals("에펠탑 높이의 3배를 달렸어요", phrase(825.0).displayValue)
        assertEquals(ComparisonForm.MULTIPLE_INT, phrase(660.0).form)
        assertEquals("에펠탑 높이의 1.3배를 달렸어요", phrase(412.5).displayValue)
        assertEquals("에펠탑 높이의 1.0배를 달렸어요", phrase(330.0).displayValue)
        assertEquals("에펠탑 높이의 2.0배를 달렸어요", phrase(643.5).displayValue)
        assertEquals(ComparisonForm.MULTIPLE_ONE_DECIMAL, phrase(643.5).form)
        assertEquals("에펠탑 높이의 49%를 달렸어요", phrase(163.02).displayValue)
        assertEquals(ComparisonForm.HALF, phrase(163.35).form)
        assertEquals(ComparisonForm.ONE_THIRD, phrase(107.25).form)
        assertEquals("에펠탑 높이의 34%를 달렸어요", phrase(110.55).displayValue)
        assertEquals("파나마 운하의 2배를 달렸어요", phrase(164_000.0, "PANAMA_CANAL").displayValue)
        assertEquals("대한민국 둘레 2바퀴를 달렸어요", phrase(9_088_000.0, "KOREA_COASTLINE").displayValue)
        // 이름에 "한 바퀴"가 든 대상은 그 꼬리를 떼고 바퀴 수를 센다.
        assertEquals("지구 1.2바퀴를 달렸어요", phrase(48_090_000.0, "EARTH_LAP").displayValue)
        assertEquals("마리아나 해구 깊이의 7배를 달렸어요", phrase(76_958.0, "MARIANA_TRENCH").displayValue)
        assertEquals("파나마 운하의 90%를 달렸어요", phrase(73_800.0, "PANAMA_CANAL").displayValue)
        assertEquals("제주 올레길 완주의 3분의 1을 달렸어요", phrase(144_210.0, "JEJU_OLLE").displayValue)
    }

    @Test fun `ROTATE excludes the previous first only from the first position`() {
        val total = 4_000.0
        val first = ComparisonPhraseFormatter.select(total, null, Random(11))
        val next = ComparisonPhraseFormatter.select(total, first.first().targetKey, Random(11))
        assertNotEquals(first.first().targetKey, next.first().targetKey)
        assertEquals(next, ComparisonPhraseFormatter.select(total, first.first().targetKey, Random(11)))
        // 195m는 상한 1,950m(한라산)를 포함한다. 직전 첫 대상도 두 번째 자리에는 남는다.
        val pair = ComparisonPhraseFormatter.select(195.0, "EIFFEL_TOWER", Random(11))
        assertEquals(listOf("HALLASAN", "EIFFEL_TOWER"), pair.map { it.targetKey })
        assertEquals("EIFFEL_TOWER", ComparisonPhraseFormatter.select(33.0, "EIFFEL_TOWER", Random(11)).single().targetKey)
        val lowerBoundarySelections = (0..20).flatMap { ComparisonPhraseFormatter.select(3_300.0, null, Random(it)) }
        assertTrue(lowerBoundarySelections.any { it.targetKey == "EIFFEL_TOWER" })
    }

    @Test fun `SUM_ALL keeps the existing stage and assessment fixture total usable`() {
        val fixture = RecordsScenarios.generate(RecordsScenario.SUM_ALL)
        val total = fixture.foundation.runs.sumOf { it.tracking.distanceMeters }
        assertEquals(15_000.0, total)
        assertTrue(ComparisonPhraseFormatter.select(total, null, Random(11)).isNotEmpty())
    }

    private fun phrase(
        total: Double,
        key: String = "EIFFEL_TOWER",
    ) = ComparisonPhraseFormatter.format(total, ComparisonTargetCatalog.find(key)!!)
}
