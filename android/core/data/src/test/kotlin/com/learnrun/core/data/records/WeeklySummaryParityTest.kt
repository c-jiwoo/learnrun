package com.learnrun.core.data.records

import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * 018 T051(SC-005): 서버 주간 리포트 총 거리와 011 같은 주 요일별 거리 합(completed_records)이 같은지 공용 사례
 * shared/records/weekly-summary-cases.json으로 확인한다. 서버는 같은 파일을 WeeklySummaryParityTest에서 읽는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklySummaryParityTest {
    private val owner = RecordsScenarios.OWNER
    private val root = Json.parseToJsonElement(File("../../../shared/records/weekly-summary-cases.json").readText()).jsonObject
    private lateinit var account: TestAccount

    @Before fun setUp() {
        account = TestAccount.open(owner)
    }

    @After fun tearDown() = account.close()

    @Test fun `shared cases sum weekly distances to the server total`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WEEK_BARS)
            account.db.userProfileDao().upsert(fixture.foundation.profile.toEntity(revision = null, updatedAt = null))
            val base =
                fixture.foundation.runs
                    .first()
                    .toAggregate()
                    .run
            val zone = ZoneId.of(root.getValue("zoneId").jsonPrimitive.content)
            root.getValue("cases").jsonArray.forEachIndexed { index, element ->
                val case = element.jsonObject
                val name = case.getValue("name").jsonPrimitive.content
                // 사례끼리 섞이지 않게 사례마다 다른 user_id로 넣고 그 user_id로 읽는다.
                val userId = "parity-case-$index"
                case.getValue("runs").jsonArray.forEachIndexed { runIndex, run ->
                    val value = run.jsonObject
                    val local = LocalDate.parse(value.text("localDate"))
                    val startedAt = local.atTime(value.number("hour").int, 0).atZone(zone).toInstant()
                    account.db.runDao().upsertRun(
                        base.copy(
                            id = "case-$index-run-$runIndex",
                            userId = userId,
                            startedAt = startedAt,
                            start =
                                base.start.copy(
                                    zoneId = zone,
                                    localDate = local,
                                    belongingWeek = local.with(DayOfWeek.MONDAY),
                                ),
                            tracking =
                                base.tracking.copy(
                                    distanceMeters = value.number("distanceMeters").double,
                                    movingMs = value.number("movingMs").long,
                                ),
                        ),
                    )
                }
                val week = LocalDate.parse(case.text("weekStart"))
                val days =
                    account.db
                        .recordsDao()
                        .observeWeeklyDistances(userId, week)
                        .first()
                val expected = case.getValue("expected").jsonObject
                assertEquals(name, expected.number("distanceMeters").double, days.sumOf { it.meters }, 1e-6)
            }
        }

    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive
}
