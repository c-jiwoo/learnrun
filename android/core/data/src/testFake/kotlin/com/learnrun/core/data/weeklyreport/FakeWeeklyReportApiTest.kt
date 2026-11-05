package com.learnrun.core.data.weeklyreport

import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// 018 T054: fake API는 지난주부터 시나리오마다 한 주씩 내려 주고, 읽음은 처음 값만 남기며, 없는 주는 404다.
class FakeWeeklyReportApiTest {
    private val clock = FixedClock(Instant.parse("2026-10-26T00:10:00Z"), ZoneId.of("Asia/Seoul"))
    private val api = FakeWeeklyReportApi(clock)

    @Test
    fun `지난주부터 시나리오마다 한 주씩 내려 준다`() =
        runTest {
            val items = api.listWeeklyReportChanges(null).body()!!.items

            assertEquals(FakeWeeklyReportScenario.entries.size, items.size)
            assertEquals(LocalDate.parse("2026-10-19"), items.first().weekStart)
            assertEquals("GENERATED", items[0].aiStatus)
            assertEquals("REJECTED", items[1].aiStatus)
            assertNull(items[1].aiSections)
            assertEquals(listOf("ONLY"), items[2].picks.map { it.role })
            assertEquals(0, items[3].picks.size)
            assertNull(items[4].summary.previous)
        }

    @Test
    fun `읽음은 처음 값만 남기고 같은 mutationId는 같은 응답이다`() =
        runTest {
            val week = LocalDate.parse("2026-10-19")
            val mutation = UUID.randomUUID()
            val first = api.putWeeklyReportRead(week, WeeklyReportReadPutDto(mutation, clock.now())).body()!!
            val replay = api.putWeeklyReportRead(week, WeeklyReportReadPutDto(mutation, clock.now())).body()!!
            val later = api.putWeeklyReportRead(week, WeeklyReportReadPutDto(UUID.randomUUID(), clock.now().plusSeconds(60))).body()!!

            assertEquals(clock.now(), first.readAt)
            assertEquals(first, replay)
            assertEquals(clock.now(), later.readAt)
        }

    @Test
    fun `없는 주는 404 WEEKLY_REPORT_NOT_FOUND다`() =
        runTest {
            val response = api.getWeeklyReport(LocalDate.parse("2026-01-05"))

            assertEquals(404, response.code())
            assertEquals(true, response.errorBody()!!.string().contains(WeeklyReportApi.NOT_FOUND))
        }
}
