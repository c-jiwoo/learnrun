package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// T048: 한 달 전 같은 날짜의 돌아보기(FR-016, research R11). 없는 날짜는 건너뛰고 두 번 달린 날은 합계다.
class LookbackFinderTest {
    private val today = LocalDate.parse("2026-10-21")
    private val monthAgo = LocalDate.parse("2026-09-21")

    @Test
    fun `한 달 전 같은 날짜 기록이 있으면 거리와 시간을 담는다`() {
        val run = run(3_200.0, 1_200_000)

        val item = LookbackFinder.find(today) { if (it == monthAgo) listOf(run) else emptyList() }!!

        assertEquals(monthAgo, item.baseDate)
        assertEquals(listOf(run.runId), item.runIds)
        assertEquals("한 달 전 오늘은 3.2km를 20분 달렸어요", item.text)
    }

    @Test
    fun `없는 날짜는 돌아보기를 붙이지 않는다`() {
        // 3/31의 한 달 전 2/31은 없다. minusMonths는 2/28로 맞추므로 일을 비교해 건너뛴다.
        val item = LookbackFinder.find(LocalDate.parse("2026-03-31")) { listOf(run(3_000.0, 900_000)) }

        assertNull(item)
    }

    @Test
    fun `같은 날 두 번 달렸으면 거리와 시간을 더한다`() {
        val item = LookbackFinder.find(today) { listOf(run(2_000.0, 600_000), run(1_500.0, 540_000)) }!!

        assertEquals(3_500.0, item.totalDistanceMeters)
        assertEquals(1_140_000L, item.totalMovingMs)
        assertEquals("한 달 전 오늘은 3.5km를 19분 달렸어요", item.text)
    }

    @Test
    fun `기록이 없으면 null이다`() {
        assertNull(LookbackFinder.find(today) { emptyList() })
    }

    @Test
    fun `기준 날짜를 인자로 받아 미리보기 날짜에도 쓴다`() {
        val friday = LocalDate.parse("2026-10-23")
        var asked: LocalDate? = null

        LookbackFinder.find(friday) {
            asked = it
            emptyList()
        }

        assertEquals(LocalDate.parse("2026-09-23"), asked)
    }

    private fun run(
        meters: Double,
        movingMs: Long,
    ) = LookbackRun(Id(UUID.randomUUID()), meters, movingMs, Instant.parse("2026-09-21T22:00:00Z"))
}
