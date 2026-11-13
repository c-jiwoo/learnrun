package com.learnrun.core.data.records

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.stage.WeeklyRunGuideRepositoryImpl
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.fixtures.records.FakeRecordsFeedbackRepository
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.Optional
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklySummaryDaoTest {
    private lateinit var account: TestAccount
    private val owner = RecordsScenarios.OWNER
    private val today = LocalDate.of(2026, 10, 23)
    private val week = LocalDate.of(2026, 10, 19)

    @Before fun setUp() {
        account = TestAccount.open(owner)
    }

    @After fun tearDown() = account.close()

    @Test fun `MISSING_SUMMARY_READER lets the collector handle the failure`() =
        runTest {
            val summaries =
                RecordsReadRepositoryImpl(account.databases, FakeRecordsFeedbackRepository(), Optional.empty())
                    .observeWeeklySummary()

            val failed = summaries.map { false }.catch { emit(true) }.first()

            assertTrue(failed)
        }

    @Test fun `WINDOW_7D includes both saved date endpoints excludes active future and foreign runs`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WINDOW_7D)
            account.db.seedRecords(fixture)
            val base =
                fixture.foundation.runs
                    .last()
                    .toAggregate()
                    .run
            account.db.runDao().upsertRun(base.copy(id = "boundary", start = base.start.copy(localDate = today.minusDays(6))))
            account.db.runDao().upsertRun(base.copy(id = "today", start = base.start.copy(localDate = today)))
            account.db.runDao().upsertRun(base.copy(id = "future", start = base.start.copy(localDate = today.plusDays(1))))
            account.db.runDao().upsertRun(base.copy(id = "active", tracking = base.tracking.copy(endedAt = null)))
            fixture.otherUser.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val rows =
                account.db
                    .recordsDao()
                    .observeSevenDayRuns(owner.toString(), today.minusDays(6), today)
                    .first()
            assertEquals(5, rows.size)
            assertTrue(rows.all { it.run.userId == owner.toString() && it.run.start.localDate in today.minusDays(6)..today })
        }

    // S15P31E104-579: 무효 측정은 최근 7일 횟수·평균에서 빼고, 기록 목록 쿼리는 그대로 둔다.
    @Test fun `INVALID_MEASUREMENT stays out of the seven day summary`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WINDOW_7D)
            account.db.seedRecords(fixture)
            val dao = account.db.recordsDao()
            val before = dao.observeSevenDayRuns(owner.toString(), today.minusDays(6), today).first()
            val target = before.first().run
            account.db.stageDao().upsertMeasurements(listOf(invalidMeasurementFor(target.id, target.userId)))

            val after = dao.observeSevenDayRuns(owner.toString(), today.minusDays(6), today).first()
            assertEquals(before.size - 1, after.size)
            assertTrue(after.none { it.run.id == target.id })
            assertEquals(after.map { it.run.id }, dao.getSevenDayRuns(owner.toString(), today.minusDays(6), today).map { it.run.id })
            assertTrue(dao.getItem(owner.toString(), target.id) != null)
        }

    @Test fun `WEEK_BARS fills seven days and includes only saved week completed distances`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WEEK_BARS)
            account.db.seedRecords(fixture)
            val summary = repository().observeWeeklySummary().first()
            assertEquals((0L..6L).map { week.plusDays(it) }, summary.dailyDistances.map { it.date })
            assertEquals(listOf(0, 2, 4), summary.dailyDistances.mapIndexedNotNull { index, value -> index.takeIf { value.meters > 0 } })
            assertNull(summary.weeklyCompleted)
            assertNull(summary.weeklyTarget)
        }

    @Test fun `WEEK_4_OF_3 RECOGNIZED_INVARIANT reads actual 004 guide and includes assessment distance`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3)
            account.db.seedRecords(fixture)
            val guides = WeeklyRunGuideRepositoryImpl(account.databases)
            fixture.foundation.weeklyRunGuides.forEach { guides.merge(it) }
            val savedGuide = guides.observeWeeklyGuide(week).first()!!
            val summary = repository().observeWeeklySummary().first()
            assertEquals(4, savedGuide.completedRuns)
            assertEquals(
                fixture.foundation.runs.count {
                    it.start.belongingWeek == week && it.judgement.stageRunRecognized == true
                },
                summary.weeklyCompleted,
            )
            assertEquals(4, summary.weeklyCompleted)
            assertEquals(3, summary.weeklyTarget)
            assertEquals(
                fixture.foundation.runs
                    .filter {
                        it.start.belongingWeek == week
                    }.sumOf { it.tracking.distanceMeters },
                summary.dailyDistances.sumOf { it.meters },
                0.001,
            )
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM stage_states WHERE user_id = ?", arrayOf(owner.toString()))
            assertNull(repository().observeWeeklySummary().first().weeklyCompleted)
        }

    @Test fun `SUNDAY_WATCH_LATE preserves saved week and snapshot after reception`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.SUNDAY_WATCH_LATE)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.single()
            val before = account.db.runDao().getAggregate(run.id.toString())!!
            assertEquals(today.minusDays(5), before.run.start.localDate)
            assertEquals(
                0.0,
                repository()
                    .observeWeeklySummary()
                    .first()
                    .dailyDistances
                    .sumOf { it.meters },
                0.0,
            )
            val previous =
                account.db
                    .recordsDao()
                    .observeWeeklyDistances(owner.toString(), week.minusWeeks(1))
                    .first()
            assertEquals(run.tracking.distanceMeters, previous.single().meters, 0.001)
            assertEquals(before, account.db.runDao().getAggregate(run.id.toString()))
        }

    @Test fun `DUP_RESEND preserves distinct ids at same start and updates each id once`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DUP_RESEND)
            account.db.seedRecords(fixture)
            val runs = fixture.foundation.runs
            runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val summary = repository().observeWeeklySummary().first()
            assertEquals(2, summary.runCount)
            assertEquals(runs.sumOf { it.tracking.distanceMeters }, summary.dailyDistances.sumOf { it.meters }, 0.001)
            val changed = runs.first().let { it.copy(tracking = it.tracking.copy(distanceMeters = 9_000.0)) }
            val expectedTotal = 9_000.0 + runs.last().tracking.distanceMeters
            repository().observeWeeklySummary().filter { it.dailyDistances.sumOf { day -> day.meters } == expectedTotal }.test {
                expectNoEvents()
                account.db.runDao().upsertAggregate(changed.toAggregate())
                val updated = awaitItem()
                assertEquals(2, updated.runCount)
                assertEquals(expectedTotal, updated.dailyDistances.sumOf { it.meters }, 0.001)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test fun `WEEK_4_OF_3 follows guide updates without recounting stored runs`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3)
            account.db.seedRecords(fixture)
            val guides = WeeklyRunGuideRepositoryImpl(account.databases)
            val guide = fixture.foundation.weeklyRunGuides.single()
            guides.merge(guide)
            repository().observeWeeklySummary().test {
                assertEquals(4, awaitItem().weeklyCompleted)
                // 004 안내가 먼저 갱신되고 run 동기화가 뒤따르는 동안에도 안내 값이 원본이다.
                guides.addRecognizedRuns(week, setOf(Id(UUID.fromString("00000000-0000-4000-8000-000000000099"))))
                val updated = awaitItem()
                assertEquals(5, updated.weeklyCompleted)
                assertEquals(3, updated.weeklyTarget)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test fun `AGG_PACE uses existing Golden fixture through Room`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.AGG_PACE))
            assertEquals(460.0, repository().observeWeeklySummary().first().aggregatePaceSecPerKm!!, 0.001)
        }

    @Test fun `SPLIT_AVG excludes final residual segment in existing fixture`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.SPLIT_AVG)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.first()
            account.db.runDao().upsertAggregate(
                run.copy(tracking = run.tracking.copy(gapSplits = listOf(Split(0, 1_000.0, 100_000, 100.0)))).toAggregate(),
            )
            val splits = repository().observeWeeklySummary().first().splitPaces
            assertEquals(listOf(0, 1, 2), splits.map { it.index })
            assertEquals(listOf(2, 1, 1), splits.map { it.sampleCount })
            assertEquals((400_000.0 + 857_142.0) / 2_000.0, splits.first().paceSecPerKm, 0.001)
            assertEquals(400.0, splits.last().paceSecPerKm, 0.001)
        }

    @Test fun `CADENCE_WEIGHTED refreshes current revision and excludes missing samples`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.CADENCE_WEIGHTED)
            account.db.seedRecords(fixture)
            val summary = repository().observeWeeklySummary().first()
            assertEquals(173.333333, summary.weightedCadenceSpm!!, 0.001)
            assertEquals(1_800_000L, summary.cadenceValidMs)
            val run = fixture.foundation.runs.first()
            val changed = run.copy(tracking = run.tracking.copy(cadenceSamples = emptyList()))
            val aggregate = changed.toAggregate()
            account.db.runDao().upsertAggregate(
                aggregate.copy(
                    run =
                        aggregate.run.copy(
                            sync =
                                aggregate.run.sync.copy(
                                    trackingLocalRevision =
                                        aggregate.run.sync.trackingLocalRevision + 1,
                                ),
                        ),
                ),
            )
            assertEquals(180.0, repository().observeWeeklySummary().first().weightedCadenceSpm!!, 0.001)
        }

    @Test fun `CADENCE_WEIGHTED excludes invalid stored samples without changing other metrics or judgements`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.CADENCE_WEIGHTED)
            account.db.seedRecords(fixture)
            val records = repository()
            val before = records.observeWeeklySummary().first()
            // 먼저 캐시를 만든 뒤 유효성만 바꿔도 무효 판정이 집계에 반영돼야 한다.
            val invalid =
                fixture.foundation.runs.first().let { run ->
                    run.copy(tracking = run.tracking.copy(cadenceValid = false)).toAggregate()
                }
            assertTrue(invalid.cadenceSamples.isNotEmpty())
            account.db.runDao().upsertAggregate(invalid)
            val mixed = records.observeWeeklySummary().first()
            assertEquals(180.0, mixed.weightedCadenceSpm!!, 0.001)
            assertEquals(1_200_000L, mixed.cadenceValidMs)
            val remaining =
                fixture.foundation.runs[1].let { run ->
                    run.copy(tracking = run.tracking.copy(cadenceValid = false)).toAggregate()
                }
            account.db.runDao().upsertAggregate(remaining)
            val allInvalid = records.observeWeeklySummary().first()
            assertNull(allInvalid.weightedCadenceSpm)
            assertEquals(0L, allInvalid.cadenceValidMs)
            assertEquals(
                before,
                allInvalid.copy(weightedCadenceSpm = before.weightedCadenceSpm, cadenceValidMs = before.cadenceValidMs),
            )
            assertEquals(invalid, account.db.runDao().getAggregate(invalid.run.id))
            assertEquals(remaining, account.db.runDao().getAggregate(remaining.run.id))
        }

    @Test fun `NO_RECENT emits missing averages rather than zero`() =
        runTest {
            account.db.seedRecords(RecordsScenarios.generate(RecordsScenario.NO_RECENT))
            val summary = repository().observeWeeklySummary().first()
            assertEquals(0, summary.runCount)
            assertNull(summary.aggregatePaceSecPerKm)
            assertNull(summary.weightedCadenceSpm)
        }

    @Test fun `CADENCE_WEIGHTED batch refreshes mixed caches and isolates owned completed runs`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.CADENCE_WEIGHTED)
            account.db.seedRecords(fixture)
            val projector = CadenceSummaryProjector(account.db)
            val dao = account.db.runCadenceSummaryDao()
            val base = fixture.foundation.runs.first()

            fun copyRun() = base.copy(id = Id(UUID.randomUUID())).toAggregate()
            val cached = base.toAggregate()
            val staleServer = copyRun()
            val staleLocal = copyRun()
            val missing = copyRun()
            val cleared = copyRun()
            val foreign = copyRun().let { it.copy(run = it.run.copy(userId = "other-user")) }
            val active = copyRun().let { it.copy(run = it.run.copy(tracking = it.run.tracking.copy(endedAt = null))) }
            val inputs = listOf(cached, staleServer, staleLocal, missing, cleared, foreign, active)
            inputs.forEach { account.db.runDao().upsertAggregate(it) }
            for (input in listOf(cached, staleServer, staleLocal, cleared)) {
                projector.refresh(owner.toString(), input.run.id)
            }
            val cachedSummary = dao.getCurrent(owner.toString(), cached.run.id)!!
            val foreignSummary = projector.refresh("other-user", foreign.run.id)!!
            val serverChanged =
                staleServer.copy(
                    run =
                        staleServer.run.copy(
                            sync =
                                staleServer.run.sync.copy(
                                    trackingRevision =
                                        (staleServer.run.sync.trackingRevision ?: 0) + 1,
                                ),
                        ),
                    cadenceSamples = staleServer.cadenceSamples.map { it.copy(spm = 190.0) },
                )
            val localChanged =
                staleLocal.copy(
                    run =
                        staleLocal.run.copy(
                            sync =
                                staleLocal.run.sync.copy(
                                    trackingLocalRevision =
                                        staleLocal.run.sync.trackingLocalRevision + 1,
                                ),
                        ),
                    cadenceSamples = staleLocal.cadenceSamples.map { it.copy(spm = 200.0) },
                )
            val noSamples =
                cleared.copy(
                    run =
                        cleared.run.copy(
                            sync =
                                cleared.run.sync.copy(
                                    trackingLocalRevision = cleared.run.sync.trackingLocalRevision + 1,
                                ),
                        ),
                    cadenceSamples = emptyList(),
                )
            listOf(serverChanged, localChanged, noSamples).forEach { account.db.runDao().upsertAggregate(it) }

            val result = projector.refreshBatch(owner.toString(), inputs.map { it.run.id })

            assertEquals(setOf(cached.run.id, staleServer.run.id, staleLocal.run.id, missing.run.id), result.keys)
            assertEquals(cachedSummary, result[cached.run.id])
            assertEquals(190.0, result[staleServer.run.id]!!.avgSpm, 0.001)
            assertEquals(200.0, result[staleLocal.run.id]!!.avgSpm, 0.001)
            assertEquals(cachedSummary.avgSpm, result[missing.run.id]!!.avgSpm, 0.001)
            assertEquals(result[staleServer.run.id], dao.getCurrent(owner.toString(), staleServer.run.id))
            assertEquals(result[staleLocal.run.id], dao.getCurrent(owner.toString(), staleLocal.run.id))
            assertEquals(foreignSummary, dao.getCurrent("other-user", foreign.run.id))
            account.db.openHelper.readableDatabase
                .query(
                    "SELECT COUNT(*) FROM run_cadence_summaries WHERE run_id = ?",
                    arrayOf(cleared.run.id),
                ).use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals(0, cursor.getInt(0))
                }
        }

    @Test fun `LOCKED_ACCOUNT emits no fabricated summary`() =
        runTest {
            val records = repository()
            account.databases.lock()
            records.observeWeeklySummary().test {
                expectNoEvents()
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun repository(): RecordsReadRepositoryImpl {
        val clock = RecordsScenarios.clock()
        val reader =
            WeeklySummaryReader(
                account.databases,
                WeeklyRunGuideRepositoryImpl(account.databases),
                clock,
                ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock),
            )
        return RecordsReadRepositoryImpl(account.databases, FakeRecordsFeedbackRepository(), Optional.empty(), reader)
    }
}
