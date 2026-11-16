package com.learnrun.core.data.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.dao.RunDao
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.domain.model.run.CheckIn
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.stage.JourneyKind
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
import java.time.Instant

// Robolectric 4.17은 SDK 37을 지원하지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunAggregateDaoTest {
    private lateinit var db: LearnRunDatabase
    private lateinit var runDao: RunDao

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        runDao = db.runDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `1_6_0 시작 조건과 연속 거리 및 고정 시간 안 거리와 안내가 왕복한다`() =
        runTest {
            val base = RunFixtures.fullRun()
            val measurement =
                FixedTimeDistanceMeasurement(base.id, 1_800_000, 3970.0, base.startedAt.plusSeconds(1800), base.endedAt!!, "report-1.3.0")
            val record =
                base.copy(
                    start =
                        base.start.copy(
                            journeyId = RunFixtures.runId(91),
                            journeyKind = JourneyKind.EXTEND,
                            stageRuleVersion = "stage-2.0.0",
                        ),
                    tracking = base.tracking.copy(maxContinuousDistanceMeters = 3500.0),
                    report =
                        base.report!!.copy(
                            fixedTimeDistanceMeasurement = measurement,
                            recommendation =
                                Recommendation(
                                    RecommendationKind.CHALLENGE,
                                    null,
                                    null,
                                    null,
                                    LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7),
                                ),
                        ),
                )
            runDao.upsertAggregate(record.toAggregate())
            assertEquals(record, runDao.getAggregate(record.id.toString())!!.toDomain())
            // report를 없애면 고정 시간 안 거리 행도 지워지고 되살아나지 않는다.
            runDao.upsertAggregate(record.copy(report = null).toAggregate())
            assertNull(runDao.getAggregate(record.id.toString())!!.toDomain().report)
        }

    @Test
    fun `1_1_0 필드를 모두 채운 run aggregate가 그대로 돌아온다`() =
        runTest {
            val record = RunFixtures.fullRun()

            runDao.upsertAggregate(record.toAggregate())

            assertEquals(record, runDao.getAggregate(record.id.toString())!!.toDomain())
        }

    @Test
    fun `1_1_0 하위 표 값이 각 표에 저장된다`() =
        runTest {
            val record = RunFixtures.fullRun()
            runDao.upsertAggregate(record.toAggregate())

            val stored = runDao.getAggregate(record.id.toString())!!
            assertEquals(
                listOf(TrackSegmentKind.SIGNAL_LOST, TrackSegmentKind.STOPPED_EXCLUDED),
                stored.segments.sortedBy { it.seq }.map { it.kind },
            )
            assertEquals("008-1", stored.fatigueEvaluation!!.ruleVersion)
            assertEquals(3, stored.elevationProfile!!.points.size)
            assertEquals(listOf("KNEE", "ANKLE"), stored.checkIn!!.painAreas)
            assertEquals(0.031, stored.run.report.splitPaceCv!!, 0.0)
            assertEquals(GapSource.DEM, stored.run.report.gapSource)
            assertEquals(
                "improve.fatigue",
                stored.run.report.improvement!!
                    .phraseKey,
            )
            assertEquals(true, stored.run.tracking.completed)
        }

    @Test
    fun `빈 목록과 null을 구분해 저장한다`() =
        runTest {
            val fresh = RunFixtures.freshAssessmentRun()
            val withEmptyLists = RunFixtures.freshAssessmentRun(RunFixtures.runId(3))
            val emptied =
                withEmptyLists.copy(
                    tracking = withEmptyLists.tracking.copy(heartRateSamples = emptyList()),
                )

            runDao.upsertAggregate(fresh.toAggregate())
            runDao.upsertAggregate(emptied.toAggregate())

            val freshBack = runDao.getAggregate(fresh.id.toString())!!.toDomain()
            assertEquals(fresh, freshBack)
            assertNull(freshBack.tracking.heartRateSamples)
            assertNull(freshBack.report)
            assertNull(freshBack.checkIn)
            assertNull(freshBack.goalSnapshot.goal)

            val emptiedBack = runDao.getAggregate(emptied.id.toString())!!.toDomain()
            assertEquals(emptyList<Any>(), emptiedBack.tracking.heartRateSamples)
        }

    @Test
    fun `하위 표는 seq·index·입력 순서를 지킨다`() =
        runTest {
            val record = RunFixtures.fullRun()
            val aggregate = record.toAggregate()
            // 행을 거꾸로 넣어도 읽을 때 순서가 같아야 한다.
            runDao.upsertAggregate(
                aggregate.copy(
                    routePoints = aggregate.routePoints.reversed(),
                    splits = aggregate.splits.reversed(),
                    pauses = aggregate.pauses.reversed(),
                    voiceLogs = aggregate.voiceLogs.reversed(),
                ),
            )

            val back = runDao.getAggregate(record.id.toString())!!.toDomain()
            assertEquals(record.tracking.routePoints, back.tracking.routePoints)
            assertEquals(record.tracking.splits, back.tracking.splits)
            assertEquals(record.tracking.gapSplits, back.tracking.gapSplits)
            // pause·음성 기록은 시각 순이 아니라 저장한 순서다.
            assertEquals(record.tracking.pauses, back.tracking.pauses)
            assertEquals(record.tracking.voiceLogs, back.tracking.voiceLogs)
        }

    @Test
    fun `다시 저장하면 하위 표를 새 값으로 바꾼다`() =
        runTest {
            val record = RunFixtures.fullRun()
            runDao.upsertAggregate(record.toAggregate())

            val updated =
                record.copy(
                    tracking = record.tracking.copy(routePoints = record.tracking.routePoints.take(1), segments = emptyList()),
                    report = null,
                )
            runDao.upsertAggregate(updated.toAggregate())

            val back = runDao.getAggregate(record.id.toString())!!
            assertEquals(1, back.routePoints.size)
            assertTrue(back.segments.isEmpty())
            assertNull(back.calorieEstimate)
            assertNull(back.elevationProfile)
            assertEquals(updated, back.toDomain())
        }

    @Test
    fun `1_0_0 체크인의 painArea를 한 항목 painAreas로 읽는다`() =
        runTest {
            val record = RunFixtures.fullRun()
            runDao.upsertAggregate(record.toAggregate())
            @Suppress("DEPRECATION")
            runDao.upsertCheckIn(
                record.checkIn!!.toAggregateCheckIn().copy(painArea = "KNEE", painAreas = null),
            )

            val checkIn = runDao.getAggregate(record.id.toString())!!.toDomain().checkIn!!
            assertEquals(listOf("KNEE"), checkIn.painAreas)
        }

    @Test
    fun `동기화 메타데이터를 보존한다`() =
        runTest {
            val record = RunFixtures.fullRun()
            val sync =
                RunSyncColumns(
                    contractVersion = "1.0.0",
                    revision = 7,
                    updatedAt = Instant.parse("2026-10-19T10:00:00Z"),
                    startRevision = 1,
                    trackingRevision = 4,
                    reportRevision = 1,
                    judgementRevision = 1,
                    startLocalRevision = 1,
                    trackingLocalRevision = 5,
                    reportLocalRevision = 1,
                    judgementLocalRevision = 1,
                )
            runDao.upsertAggregate(record.toAggregate(sync))

            assertEquals(sync, runDao.getAggregate(record.id.toString())!!.run.sync)
        }

    @Test
    fun `run을 관찰하면 저장할 때마다 새 값을 받는다`() =
        runTest {
            val record = RunFixtures.freshAssessmentRun()
            runDao.observeAggregate(record.id.toString()).test {
                assertNull(awaitItem())
                runDao.upsertAggregate(record.toAggregate())
                assertEquals(record, awaitItem()!!.toDomain())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `목록은 startedAt 내림차순 keyset 페이지와 종류 조건을 따른다`() =
        runTest {
            val first = RunFixtures.freshAssessmentRun(RunFixtures.runId(10), RunFixtures.START)
            val second = RunFixtures.freshAssessmentRun(RunFixtures.runId(11), RunFixtures.START.plusSeconds(3600))
            val maintenance = RunFixtures.fullRun(RunFixtures.runId(12))
            listOf(first, second, maintenance).forEach { runDao.upsertAggregate(it.toAggregate()) }

            val page =
                runDao.loadPage(
                    kinds = listOf(RunKind.ASSESSMENT),
                    fromLocalDate = null,
                    toLocalDate = null,
                    beforeStartedAt = null,
                    limit = 10,
                )
            assertEquals(listOf(second.id, first.id), page.map { it.toDomain().id })

            val next =
                runDao.loadPage(
                    kinds = listOf(RunKind.ASSESSMENT),
                    fromLocalDate = null,
                    toLocalDate = null,
                    beforeStartedAt = second.startedAt,
                    limit = 10,
                )
            assertEquals(listOf(first.id), next.map { it.toDomain().id })
        }

    private fun CheckIn.toAggregateCheckIn() = RunFixtures.fullRun(runId).toAggregate().checkIn!!
}
