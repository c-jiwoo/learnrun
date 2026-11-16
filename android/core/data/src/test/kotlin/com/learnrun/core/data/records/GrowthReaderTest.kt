package com.learnrun.core.data.records

import app.cash.turbine.test
import com.learnrun.core.data.db.entity.GoalColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.records.GrowthMetric
import com.learnrun.core.domain.records.GrowthValueState
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.core.fixtures.records.FakeRecordsFeedbackRepository
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.YearMonth
import java.util.Optional
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GrowthReaderTest {
    private lateinit var account: TestAccount

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
    }

    @After fun tearDown() = account.close()

    private fun repository() = RecordsReadRepositoryImpl(account.databases, FakeRecordsFeedbackRepository(), Optional.empty())

    @Test fun `DISTANCE_LINE repository reads Golden completed own-user rows once`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE)
            account.db.seedRecords(fixture)
            fixture.otherUser.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            fixture.foundation.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val active =
                fixture.foundation.runs
                    .last()
                    .toAggregate()
                    .run
            account.db.runDao().upsertRun(active.copy(id = "active", tracking = active.tracking.copy(endedAt = null)))
            val excluded =
                RecordsScenarios
                    .generate(RecordsScenario.WEEK_4_OF_3, seed = RecordsScenarios.SEED + 1)
                    .foundation.runs
                    .filter { it.kind == RunKind.MAINTENANCE }
                    .map { it.toAggregate() }
            excluded.forEach { account.db.runDao().upsertAggregate(it) }
            val expectedIds =
                fixture.foundation.runs
                    .map { it.id.toString() }
                    .toSet()
            assertEquals(
                expectedIds,
                account.db
                    .recordsDao()
                    .observeGrowthRuns(RecordsScenarios.OWNER.toString())
                    .first()
                    .map { it.run.id }
                    .toSet(),
            )
            val result = repository().observeGrowth(null, null).first()
            assertEquals(
                listOf(2000.0, 2400.0, 2800.0, 3000.0),
                result.series
                    .single()
                    .points
                    .map { it.value },
            )
            assertEquals(
                fixture.foundation.runs
                    .map { it.id }
                    .toSet(),
                result.series
                    .single()
                    .points
                    .map { it.sourceRunId }
                    .toSet(),
            )
            excluded.forEach { assertEquals(it, account.db.runDao().getAggregate(it.run.id)) }
            assertEquals(
                null,
                account.db
                    .runDao()
                    .getAggregate("active")!!
                    .run.tracking.endedAt,
            )
        }

    @Test fun `RECORD_CALCULATING observes late report target row and judgement without changing stored state`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.RECORD_CALCULATING)
            account.db.seedRecords(fixture)
            val source = fixture.foundation.runs.single { it.kind == RunKind.CHALLENGE }
            val measuredFixture = RecordsScenarios.generate(RecordsScenario.RECORD_SPLIT)
            val report =
                measuredFixture.foundation.runs
                    .first { it.kind == RunKind.CHALLENGE }
                    .report!!
            val stage = account.db.stageDao().getStage(RecordsScenarios.OWNER.toString())
            val outbox = account.outbox()
            repository().observeGrowth(null, null).test {
                val first =
                    awaitItem()
                        .series
                        .single { it.key.metric == GrowthMetric.RECORD_ACTUAL }
                        .points
                        .single()
                assertEquals(GrowthValueState.CALCULATING, first.valueState)
                assertEquals(JudgementStatus.PENDING, first.judgementState)
                val supplemented = source.copy(report = report.copy(targetDistanceMeasurement = null))
                account.db.runDao().upsertAggregate(supplemented.toAggregate())
                assertEquals(
                    GrowthValueState.INCOMPLETE,
                    awaitItem()
                        .series
                        .single {
                            it.key.metric == GrowthMetric.RECORD_ACTUAL
                        }.points
                        .single()
                        .valueState,
                )
                val measured =
                    supplemented.copy(
                        report =
                            report.copy(
                                targetDistanceMeasurement =
                                    TargetDistanceMeasurement(
                                        source.id,
                                        5000.0,
                                        1880000,
                                        source.endedAt!!,
                                        source.endedAt!!,
                                        "stored-009",
                                    ),
                            ),
                    )
                account.db.runDao().insertTargetDistanceMeasurement(measured.toAggregate().targetDistanceMeasurement!!)
                val value =
                    awaitItem()
                        .series
                        .single { it.key.metric == GrowthMetric.RECORD_ACTUAL }
                        .points
                        .single()
                assertEquals(1880000.0, value.value)
                assertEquals(JudgementStatus.PENDING, value.judgementState)
                val judged =
                    measured.copy(
                        judgement = measured.judgement.copy(status = JudgementStatus.FAILED, finalizedAt = source.endedAt),
                    )
                account.db.runDao().upsertRun(judged.toAggregate().run)
                assertEquals(
                    JudgementStatus.FAILED,
                    awaitItem()
                        .series
                        .single {
                            it.key.metric == GrowthMetric.RECORD_ACTUAL
                        }.points
                        .single()
                        .judgementState,
                )
                assertEquals(judged.toAggregate(), account.db.runDao().getAggregate(source.id.toString()))
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(stage, account.db.stageDao().getStage(RecordsScenarios.OWNER.toString()))
            assertEquals(outbox, account.outbox())
        }

    @Test fun `AXIS_CHANGED leaves immediate profile edits and applied ladder untouched until owner update`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.AXIS_CHANGED)
            account.db.seedRecords(fixture)
            val owner = RecordsScenarios.OWNER.toString()
            val profile = account.db.userProfileDao().get(owner)
            val before = account.db.stageDao().getStage(owner)!!
            val originals = fixture.foundation.runs.map { account.db.runDao().getAggregate(it.id.toString()) }
            repository().observeGrowth(null, null).test {
                assertEquals(Axis.DISTANCE, awaitItem().axis)
                assertEquals(before, account.db.stageDao().getStage(owner))
                assertEquals(profile, account.db.userProfileDao().get(owner))
                val goal = GoalColumns.of(Goal(Axis.DURATION, durationMs = 1200000))
                account.db.stageDao().upsertStage(
                    before.copy(axis = Axis.DURATION, maintenanceGoal = goal, challengeGoal = goal, firstStageGoal = goal),
                )
                val changed = awaitItem()
                assertEquals(Axis.DURATION, changed.axis)
                assertTrue(Axis.DISTANCE in changed.availableAxes)
                assertTrue(changed.series.isEmpty())
                cancelAndIgnoreRemainingEvents()
            }
            assertFalse(
                repository()
                    .observeGrowth(Axis.DISTANCE, null)
                    .first()
                    .series
                    .isEmpty(),
            )
            assertEquals(originals, fixture.foundation.runs.map { account.db.runDao().getAggregate(it.id.toString()) })
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `CONFIG_SPLIT observes measurement supplementation and replacement history`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.CONFIG_SPLIT)
            account.db.seedRecords(fixture)
            repository().observeGrowth(Axis.DURATION, null).test {
                assertTrue(awaitItem().ladderHistory.isEmpty())
                account.db.stageDao().insertHistory(fixture.foundation.ladderReplacements.map { it.toEntity() })
                assertEquals(fixture.foundation.ladderReplacements, awaitItem().ladderHistory)
                val measurement = fixture.foundation.measurements.last()
                account.db.stageDao().upsertMeasurements(listOf(measurement.copy(sustainedMs = 730000).toEntity()))
                val updated = awaitItem().series.flatMap { it.points }.single { it.measurementId == measurement.id }
                assertEquals(730000.0, updated.value)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test fun `reader uses the active journey axis and stored fixed time distance rows with journey fields`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DURATION_SPLIT)
            account.db.seedRecords(fixture)
            val base = fixture.foundation.runs.single { it.kind == RunKind.CHALLENGE }
            val journeyId = Id(UUID.fromString("0a000000-0000-4000-8000-000000000001"))
            val fixed = Goal(Axis.DURATION, durationMs = FIXED_30)
            val extend =
                base.copy(
                    start =
                        base.start.copy(
                            journeyId = journeyId,
                            journeyKind = JourneyKind.EXTEND,
                            stageRuleVersion = StageRuleConfig.RULE_VERSION,
                            currentStageNumber = 3,
                            selectedStageNumber = 3,
                            challengeStageNumber = 4,
                        ),
                    goalSnapshot = base.goalSnapshot.copy(goal = fixed.copy(distanceMeters = 4_600.0)),
                    report =
                        base.report!!.copy(
                            fixedTimeDistanceMeasurement =
                                FixedTimeDistanceMeasurement(base.id, FIXED_30, 4_400.0, base.endedAt!!, base.endedAt!!, "report-1.3.0"),
                        ),
                )
            account.db.runDao().upsertAggregate(extend.toAggregate())
            val journey =
                Journey(
                    journeyId,
                    RecordsScenarios.OWNER,
                    JourneyKind.EXTEND,
                    Axis.DURATION,
                    fixed,
                    fixed.copy(distanceMeters = 5_000.0),
                    fixture.foundation.stageState!!.ladderId,
                    30,
                    JourneyStartBasis.MEASUREMENT,
                    null,
                    base.startedAt.minusSeconds(86_400),
                    null,
                    null,
                )
            account.db.journeyDao().upsertJourneys(listOf(journey.toEntity()))
            val view = repository().observeGrowth(null, null).first()
            assertEquals(Axis.DURATION, view.axis)
            assertEquals(FIXED_30, view.fixedDurationMs)
            assertEquals(listOf(FIXED_30), view.availableFixedDurationsMs)
            assertEquals(JourneyKind.EXTEND, view.journeyKinds[journeyId])
            val point =
                view.series
                    .single { it.key.metric == GrowthMetric.FIXED_TIME_DISTANCE }
                    .points
                    .single()
            assertEquals(4_400.0, point.value)
            assertEquals(journeyId, point.journeyId)
            assertEquals(JourneyKind.EXTEND, point.journeyKind)
            assertEquals(StageRuleConfig.RULE_VERSION, point.ruleVersion)
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `reader fills totals and first to latest month body signals from stored runs without refreshing cadence cache`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE)
            account.db.seedRecords(fixture)
            val owner = RecordsScenarios.OWNER.toString()
            val runs = fixture.foundation.runs
            // 첫 run만 9월, 나머지는 11월로 옮겨 달별 묶음을 고정한다.
            val moved =
                runs.mapIndexed { index, run ->
                    val date = if (index == 0) LocalDate.of(2026, 9, 3) else LocalDate.of(2026, 11, 2 + index)
                    run.copy(
                        start = run.start.copy(localDate = date),
                        tracking = run.tracking.copy(cadenceValid = true),
                        judgement = run.judgement.copy(promotionApplied = index == runs.lastIndex),
                    )
                }
            moved.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val cached = moved.last().toAggregate().run
            account.db.runCadenceSummaryDao().upsert(
                RunCadenceSummaryEntity(cached.id, 170.0, 600_000, cached.sync.trackingRevision ?: 0, cached.sync.trackingLocalRevision),
            )
            val view = repository().observeGrowth(null, null).first()
            val totals = view.totals!!
            assertEquals(runs.size, totals.runCount)
            assertEquals(runs.sumOf { it.tracking.distanceMeters }, totals.totalMeters, 0.001)
            assertEquals(1, totals.promotedCount)
            val body = view.bodySignals!!
            val first = moved.first().tracking
            assertEquals(YearMonth.of(2026, 9), body.first.month)
            assertEquals(first.movingMs.toDouble() / first.distanceMeters, body.first.paceSecPerKm!!, 0.001)
            assertNull(body.first.cadenceSpm)
            val rest = moved.drop(1).map { it.tracking }
            assertEquals(YearMonth.of(2026, 11), body.latest.month)
            assertEquals(rest.sumOf { it.movingMs }.toDouble() / rest.sumOf { it.distanceMeters }, body.latest.paceSecPerKm!!, 0.001)
            assertEquals(170.0, body.latest.cadenceSpm!!, 0.001)
            assertEquals(listOf(body.first, body.latest), body.months)
            // 성장세는 캐시를 읽기만 한다. 없던 캐시를 새로 만들지 않는다.
            assertNull(account.db.runCadenceSummaryDao().getCurrent(owner, moved.first().id.toString()))
        }

    @Test fun `reader leaves totals and body signals empty for a past goal view and still fills them for the main view`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE)
            account.db.seedRecords(fixture)
            // 몸 신호는 비교할 달이 2개 이상일 때만 생기므로 첫 run을 9월로 옮긴다.
            fixture.foundation.runs.forEachIndexed { index, run ->
                val date = if (index == 0) LocalDate.of(2026, 9, 3) else LocalDate.of(2026, 11, 2 + index)
                account.db.runDao().upsertAggregate(run.copy(start = run.start.copy(localDate = date)).toAggregate())
            }
            val main = repository().observeGrowth(null, null, null).first()
            assertEquals(fixture.foundation.runs.size, main.totals!!.runCount)
            assertTrue(main.bodySignals != null)
            val past = repository().observeGrowth(Axis.DISTANCE, null, null).first()
            assertNull(past.totals)
            assertNull(past.bodySignals)
            assertFalse(past.series.isEmpty())
            val pastFixed = repository().observeGrowth(null, null, FIXED_30).first()
            assertNull(pastFixed.totals)
            assertNull(pastFixed.bodySignals)
        }

    @Test fun `reader excludes invalid measurements from totals and body signals`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DISTANCE_LINE)
            account.db.seedRecords(fixture)
            val owner = RecordsScenarios.OWNER.toString()
            val runs = fixture.foundation.runs
            // 9월 1건, 10월 1건(무효 측정·승급), 11월 나머지. 무효 run이 빠지면 10월 묶음이 사라진다.
            val moved =
                runs.mapIndexed { index, run ->
                    val date =
                        when (index) {
                            0 -> LocalDate.of(2026, 9, 3)
                            1 -> LocalDate.of(2026, 10, 3)
                            else -> LocalDate.of(2026, 11, 2 + index)
                        }
                    run.copy(
                        start = run.start.copy(localDate = date),
                        judgement = run.judgement.copy(promotionApplied = index == 1),
                    )
                }
            moved.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val invalid = moved[1]
            // 성장세는 측정 id를 UUID로 읽으므로 공용 helper(`markInvalidMeasurement`)의 문자열 id 대신 UUID id로 둔다.
            account.db.openHelper.writableDatabase
                .execSQL("UPDATE runs SET kind = 'ASSESSMENT' WHERE id = ?", arrayOf(invalid.id.toString()))
            account.db.stageDao().upsertMeasurements(
                listOf(
                    invalidMeasurementFor(invalid.id.toString(), owner).copy(id = "0b000000-0000-4000-8000-000000000001"),
                ),
            )
            val stored =
                account.db
                    .stageDao()
                    .getMeasurementByRun(invalid.id.toString())
            assertEquals(false, stored?.valid)
            val view = repository().observeGrowth(null, null).first()
            val valid = moved.filterIndexed { index, _ -> index != 1 }.map { it.tracking }
            val totals = view.totals!!
            assertEquals(valid.size, totals.runCount)
            assertEquals(0, totals.promotedCount)
            assertEquals(valid.sumOf { it.distanceMeters }, totals.totalMeters, 0.001)
            val body = view.bodySignals!!
            assertEquals(listOf(YearMonth.of(2026, 9), YearMonth.of(2026, 11)), body.months.map { it.month })
            val latest = valid.drop(1)
            assertEquals(latest.sumOf { it.movingMs }.toDouble() / latest.sumOf { it.distanceMeters }, body.latest.paceSecPerKm!!, 0.001)
        }

    private companion object {
        const val FIXED_30 = 1_800_000L
    }
}
