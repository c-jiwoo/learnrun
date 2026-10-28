package com.learnrun.core.data.records

import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.stage.WeeklyRunGuideRepositoryImpl
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklyCaloriesDaoTest {
    @Test fun `KCAL_WEEK KCAL_MISSING KCAL_FROZEN read stored estimates only`() =
        runTest {
            for (scenario in listOf(RecordsScenario.KCAL_WEEK, RecordsScenario.KCAL_MISSING, RecordsScenario.KCAL_FROZEN)) {
                val fixture = RecordsScenarios.generate(scenario)
                val account = TestAccount.open(RecordsScenarios.OWNER)
                try {
                    account.db.seedRecords(fixture)
                    val clock = RecordsScenarios.clock()
                    val summaries =
                        WeeklySummaryReader(
                            account.databases,
                            WeeklyRunGuideRepositoryImpl(account.databases),
                            clock,
                            ClockTicker(ApplicationProvider.getApplicationContext(), clock),
                        )
                    val summary = summaries.observe().first()
                    assertEquals(830.0, summary.weeklyCaloriesKcal, 0.0)
                    assertEquals(if (scenario == RecordsScenario.KCAL_MISSING) 1 else 0, summary.caloriesMissingCount)
                    val before = fixture.foundation.runs.map { account.db.runDao().getAggregate(it.id.toString()) }
                    val profile = account.db.userProfileDao().get(account.userId.toString())!!
                    account.db.userProfileDao().upsert(profile.copy(currentWeightKg = 90.0))
                    assertEquals(summary.weeklyCaloriesKcal, summaries.observe().first().weeklyCaloriesKcal, 0.0)
                    assertEquals(before, fixture.foundation.runs.map { account.db.runDao().getAggregate(it.id.toString()) })
                } finally {
                    account.close()
                }
            }
        }

    @Test fun `KCAL_STORED_WEEK filters owner week and completion`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.KCAL_WEEK)
            val account = TestAccount.open(RecordsScenarios.OWNER)
            try {
                account.db.seedRecords(fixture)
                val base =
                    fixture.foundation.runs
                        .first()
                        .toAggregate()

                suspend fun add(
                    id: String,
                    owner: String = account.userId.toString(),
                    oldWeek: Boolean = false,
                    active: Boolean = false,
                ) {
                    val run =
                        base.run.copy(
                            id = id,
                            userId = owner,
                            start =
                                base.run.start.copy(
                                    belongingWeek = if (oldWeek) LocalDate.of(2026, 10, 12) else LocalDate.of(2026, 10, 19),
                                ),
                            tracking = base.run.tracking.copy(endedAt = if (active) null else base.run.tracking.endedAt),
                        )
                    account.db.runDao().upsertRun(run)
                    // 같은 id를 재전송해도 한 행만 남는다.
                    account.db.runDao().upsertRun(run)
                }
                add("active", active = true)
                add("old", oldWeek = true)
                add(
                    "foreign",
                    owner =
                        java.util.UUID
                            .randomUUID()
                            .toString(),
                )
                val row =
                    account.db
                        .recordsDao()
                        .observeWeeklyCalories(account.userId.toString(), LocalDate.of(2026, 10, 19))
                        .first()
                assertEquals(830.0, row.kcal, 0.0)
                assertEquals(0, row.missingCount)
                // 현재 프로필 대신 저장된 계산 근거로 기본 체중 사용을 표시한다.
                val sqlite = account.db.openHelper.writableDatabase
                sqlite.execSQL("UPDATE run_calorie_estimates SET weight_source = 'DEFAULT' WHERE run_id = ?", arrayOf(base.run.id))
                assertTrue(
                    account.db
                        .recordsDao()
                        .observeWeeklyCalories(
                            account.userId.toString(),
                            LocalDate.of(2026, 10, 19),
                        ).first()
                        .defaultWeightUsed,
                )
            } finally {
                account.close()
            }
        }
}
