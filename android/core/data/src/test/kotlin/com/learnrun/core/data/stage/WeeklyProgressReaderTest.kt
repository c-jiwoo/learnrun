package com.learnrun.core.data.stage

import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.first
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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklyProgressReaderTest {
    private lateinit var account: TestAccount
    private lateinit var guides: WeeklyRunGuideRepository
    private lateinit var progress: WeeklyProgressReaderImpl
    private lateinit var nextKind: NextRunKindReaderImpl
    private lateinit var clock: FixedClock
    private val week = LocalDate.of(2026, 10, 19)
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val otherUser = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001"))

    @Before
    fun setUp() {
        account = TestAccount.open()
        clock = FixedClock(now, RunFixtures.SEOUL)
        guides = WeeklyRunGuideRepositoryImpl(account.databases)
        // T022가 제공할 API를 직접 사용한다. fake reader나 비활성 테스트로 RED를 감추지 않는다.
        progress = WeeklyProgressReaderImpl(account.databases, clock)
        nextKind = NextRunKindReaderImpl(account.databases)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `스테이지와 안내가 없으면 기준을 만들어 내지 않는다`() =
        runTest {
            assertNull(progress.observeThisWeek().first())
            assertTrue(progress.completedRuns(week).isEmpty())
            assertNull(progress.frequencyAt(week))
            assertNull(progress.firstCountingWeek())
            assertNull(nextKind.nextDefaultKind(week.plusDays(2)))
            assertNull(guides.observeWeeklyGuide(week).first())

            seedStage()
            assertNull(progress.observeThisWeek().first())
            assertNull(progress.frequencyAt(week))
            assertNull(progress.firstCountingWeek())
            assertNull(nextKind.nextDefaultKind(week))
            assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), week))
        }

    @Test
    fun `이번 주 관찰은 안내 생성과 늦은 인정 ID 추가를 다시 방출한다`() =
        runTest {
            seedStage()
            progress.observeThisWeek().test {
                assertNull(awaitItem())
                val stored = guide(frequency = 2)
                merge(stored)
                val initial = awaitItem()!!
                assertEquals(stored.weekStart, initial.weekStart)
                assertEquals(stored.completedRuns, initial.completedRuns)
                assertEquals(stored.weeklyFrequency, initial.weeklyFrequency)

                assertTrue(guides.addRecognizedRuns(week, (1..4).map(RunFixtures::runId).toSet()) is DomainResult.Success)
                val late = awaitItem()!!
                assertEquals(week, late.weekStart)
                assertEquals(4, late.completedRuns)
                assertEquals(2, late.weeklyFrequency)
                assertEquals(guides.observe(week).first()!!.completedRuns, late.completedRuns)
                assertEquals(4, progress.completedRuns(week).size)
            }
        }

    @Test
    fun `프로필과 StageState 캐시 대신 그 주 안내에 고정된 N과 완료 수를 읽는다`() =
        runTest {
            seedStage()
            account.db.userProfileDao().upsert(
                UserProfile.initial(account.userId).copy(weeklyFrequency = 5).toEntity(null, null),
            )
            val stored = guide(frequency = 2, runIds = setOf(RunFixtures.runId(1)))
            merge(stored)
            assertEquals(
                DomainResult.Success(stored),
                guides.merge(stored.copy(weeklyFrequency = 5, slotKinds = WeeklyPlanner().slotKinds(5))),
            )

            val actual = progress.observeThisWeek().first()!!
            assertEquals(2, actual.weeklyFrequency)
            assertEquals(1, actual.completedRuns)
            assertEquals(2, progress.frequencyAt(week.plusDays(6)))
            assertEquals("CHALLENGE", nextKind.nextDefaultKind(week.plusDays(6))?.name)
            assertEquals(stored, guides.observeWeeklyGuide(week).first())
            assertEquals(
                99,
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .weeklyCompletedRuns,
            )
        }

    @Test
    fun `구독 중 안내가 갱신되면 clock의 현재 주를 다시 평가한다`() =
        runTest {
            seedStage()
            merge(guide(frequency = 2, runIds = setOf(RunFixtures.runId(1))))
            merge(guide(weekStart = week.plusWeeks(1), frequency = 5))
            clock.advance(Duration.between(now, Instant.parse("2026-10-25T14:59:00Z")))
            progress.observeThisWeek().test {
                val sunday = awaitItem()!!
                assertEquals(week, sunday.weekStart)
                assertEquals(1, sunday.completedRuns)
                assertEquals(2, sunday.weeklyFrequency)

                clock.advance(Duration.ofMinutes(2))
                // T030 이전에는 자정 tick을 요구하지 않는다. 실제 Room 변경으로 재평가를 유도한다.
                assertTrue(guides.addRecognizedRuns(week, setOf(RunFixtures.runId(2))) is DomainResult.Success)
                val monday = awaitItem()!!
                assertEquals(week.plusWeeks(1), monday.weekStart)
                assertEquals(0, monday.completedRuns)
                assertEquals(5, monday.weeklyFrequency)
                assertEquals(2, guides.observe(week).first()!!.completedRuns)
            }
        }

    @Test
    fun `시간대 변경은 현재 주 조회만 바꾸고 저장된 기록의 소속 주를 옮기지 않는다`() =
        runTest {
            seedStage()
            val startedAt = Instant.parse("2026-10-18T15:10:00Z")
            seedRun(1, RunKind.MAINTENANCE, startedAt)
            merge(guide(runIds = setOf(RunFixtures.runId(1))))
            merge(guide(weekStart = week.minusWeeks(1), frequency = 2))
            progress.observeThisWeek().test {
                assertEquals(week, awaitItem()!!.weekStart)
                clock.moveTo(ZoneId.of("America/Los_Angeles"))
                assertTrue(guides.addRecognizedRuns(week, setOf(RunFixtures.runId(2))) is DomainResult.Success)
                val localSunday = awaitItem()!!
                assertEquals(week.minusWeeks(1), localSunday.weekStart)
                assertEquals(0, localSunday.completedRuns)
                assertEquals(2, localSunday.weeklyFrequency)
            }
            assertEquals(setOf(RunFixtures.runId(1), RunFixtures.runId(2)), progress.completedRuns(week).map { it.runId }.toSet())
            assertEquals(
                week,
                account.db
                    .runDao()
                    .getRun(RunFixtures.runId(1).toString())!!
                    .start.belongingWeek,
            )
        }

    @Test
    fun `과거 완료 목록은 인정된 유지 도전 인터벌만 실제 출발 시각과 함께 읽는다`() =
        runTest {
            seedStage()
            val past = week.minusWeeks(2)
            val starts =
                listOf(
                    Instant.parse("2026-10-05T01:02:03.123Z"),
                    Instant.parse("2026-10-07T04:05:06.234Z"),
                    Instant.parse("2026-10-11T14:50:00.345Z"),
                )
            listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE, RunKind.INTERVAL).forEachIndexed { index, kind ->
                seedRun(index + 1, kind, starts[index])
            }
            seedRun(4, RunKind.ASSESSMENT, starts[0].plusSeconds(60))
            seedRun(5, RunKind.MAINTENANCE, starts[1].plusSeconds(60))
            seedRun(6, RunKind.CHALLENGE, now)
            merge(guide(weekStart = past, frequency = 2, runIds = (1..3).map(RunFixtures::runId).toSet()))
            merge(guide(runIds = setOf(RunFixtures.runId(6))))

            val actual = progress.completedRuns(past.plusDays(6))
            assertEquals(3, actual.size)
            assertEquals(
                starts.mapIndexed { index, at -> RunFixtures.runId(index + 1) to at }.toMap(),
                actual.associate { it.runId to it.startedAt },
            )
            assertEquals(2, progress.frequencyAt(past.plusDays(3)))
            assertEquals(1, progress.completedRuns(week).size)
            assertEquals(3, guides.observeWeeklyGuide(past).first()!!.completedRuns)
        }

    @Test
    fun `run 상세보다 먼저 온 인정 ID는 시각 null로 보존하고 상세가 오면 실제 시각을 채운다`() =
        runTest {
            seedStage()
            val id = RunFixtures.runId(7)
            merge(guide(runIds = setOf(id)))
            val missing = progress.completedRuns(week).single()
            assertEquals(id, missing.runId)
            assertNull(missing.startedAt)
            assertEquals(1, progress.observeThisWeek().first()!!.completedRuns)

            val startedAt = Instant.parse("2026-10-21T05:06:07.456Z")
            seedRun(7, RunKind.MAINTENANCE, startedAt)
            val arrived = progress.completedRuns(week.plusDays(4)).single()
            assertEquals(id, arrived.runId)
            assertEquals(startedAt, arrived.startedAt)
            assertEquals(1, progress.observeThisWeek().first()!!.completedRuns)
        }

    @Test
    fun `첫 집계 주는 가장 이른 내 안내이며 스테이지가 없으면 null이다`() =
        runTest {
            assertNull(progress.firstCountingWeek())
            merge(guide())
            assertNull(progress.firstCountingWeek())
            seedStage()
            merge(guide(weekStart = week.minusWeeks(2)))
            merge(guide(weekStart = week.plusWeeks(1)))
            val foreign = guide(userId = otherUser, weekStart = week.minusWeeks(10))
            account.db.weeklyRunGuideDao().merge(foreign.toEntity())

            assertEquals(week.minusWeeks(2), progress.firstCountingWeek())
            // 첫 집계 주 이후에도 안내가 없는 주는 정상적인 기준 없음 상태다.
            assertNull(progress.frequencyAt(week.minusWeeks(1).plusDays(3)))
            assertTrue(progress.completedRuns(week.minusWeeks(1)).isEmpty())
            assertNull(guides.observeWeeklyGuide(week.minusWeeks(1)).first())
        }

    @Test
    fun `다음 기본 종류는 저장한 N과 완료 수로 계산하고 추가 회차는 유지다`() =
        runTest {
            seedStage()
            for (frequency in UserProfile.WEEKLY_FREQUENCY) {
                for (completed in 0..frequency + 1) {
                    val date = week.plusWeeks((frequency * 10 + completed).toLong())
                    val stored = guide(weekStart = date, frequency = frequency, runIds = (1..completed).map(RunFixtures::runId).toSet())
                    merge(stored)
                    val expected = WeeklyPlanner().nextDefaultKind(frequency, completed)
                    assertEquals(expected.name, nextKind.nextDefaultKind(date.plusDays(4))?.name)
                    assertEquals(stored, guides.observeWeeklyGuide(date).first())
                    assertTrue(stored.slotKinds.none { it == RunSlotKind.INTERVAL })
                }
            }
        }

    @Test
    fun `최고 단계의 기본 도전은 유지로 안내하되 주간 배치는 바꾸지 않는다`() =
        runTest {
            seedStage(maxStage = true)
            val stored = guide(frequency = 2, runIds = setOf(RunFixtures.runId(1)))
            merge(stored)
            assertEquals(RunSlotKind.CHALLENGE, stored.slotKinds.last())
            assertEquals("MAINTENANCE", nextKind.nextDefaultKind(week.plusDays(2))?.name)
            assertEquals(stored, guides.observeWeeklyGuide(week).first())
            assertNull(
                account.db
                    .stageDao()
                    .getStage(account.userId.toString())!!
                    .challengeGoal,
            )

            seedStage()
            assertEquals("CHALLENGE", nextKind.nextDefaultKind(week.plusDays(2))?.name)
        }

    @Test
    fun `안내가 있어도 스테이지가 없으면 다음 기본 종류는 없다`() =
        runTest {
            merge(guide(frequency = 2, runIds = setOf(RunFixtures.runId(1))))
            assertNull(nextKind.nextDefaultKind(week))
            seedStage()
            assertEquals("CHALLENGE", nextKind.nextDefaultKind(week)?.name)
            assertNull(nextKind.nextDefaultKind(week.plusWeeks(1)))
        }

    @Test
    fun `observeWeeklyGuide는 주 안의 모든 날짜를 정규화하고 늦은 ID를 다시 방출한다`() =
        runTest {
            val stored = guide(frequency = 5)
            merge(stored)
            for (day in 0L..6L) {
                assertEquals(stored, guides.observeWeeklyGuide(week.plusDays(day)).first())
            }
            assertNull(guides.observeWeeklyGuide(week.plusWeeks(1).plusDays(3)).first())
            guides.observeWeeklyGuide(week.plusDays(6)).test {
                assertEquals(stored, awaitItem())
                assertTrue(guides.addRecognizedRuns(week.plusDays(4), setOf(RunFixtures.runId(1))) is DomainResult.Success)
                val updated = awaitItem()!!
                assertEquals(stored.copy(recognizedRunIds = setOf(RunFixtures.runId(1))), updated)
                assertEquals(guides.observe(week).first(), updated)
            }
        }

    @Test
    fun `계정 전환과 로그아웃은 진행 관찰과 모든 단발 조회에서 이전 값을 지운다`() =
        runTest {
            seedStage()
            merge(guide(frequency = 2, runIds = setOf(RunFixtures.runId(1))))
            account.db.weeklyRunGuideDao().merge(
                guide(userId = otherUser, weekStart = week.minusWeeks(8), runIds = setOf(RunFixtures.runId(99))).toEntity(),
            )
            account.db.weeklyRunGuideDao().merge(
                guide(userId = otherUser, frequency = 5, runIds = (10..12).map(RunFixtures::runId).toSet()).toEntity(),
            )
            assertNull(progress.frequencyAt(week.minusWeeks(8)))
            assertTrue(progress.completedRuns(week.minusWeeks(8)).isEmpty())

            progress.observeThisWeek().test {
                assertEquals(1, awaitItem()!!.completedRuns)
                val weeklyProgress = this
                guides.observeWeeklyGuide(week.plusDays(2)).test {
                    assertEquals(2, awaitItem()!!.weeklyFrequency)
                    account.databases.open(otherUser)
                    assertNull(weeklyProgress.awaitItem())
                    assertNull(awaitItem())
                    assertTrue(progress.completedRuns(week).isEmpty())
                    assertNull(progress.frequencyAt(week))
                    assertNull(progress.firstCountingWeek())
                    assertNull(nextKind.nextDefaultKind(week))

                    seedStage()
                    val other = guide(frequency = 5, runIds = setOf(RunFixtures.runId(2), RunFixtures.runId(3)))
                    merge(other)
                    val switched = weeklyProgress.awaitItem()!!
                    assertEquals(week, switched.weekStart)
                    assertEquals(2, switched.completedRuns)
                    assertEquals(5, switched.weeklyFrequency)
                    assertEquals(other, awaitItem())
                    assertEquals(other.recognizedRunIds, progress.completedRuns(week).map { it.runId }.toSet())
                    assertEquals(5, progress.frequencyAt(week))
                    assertEquals(week, progress.firstCountingWeek())
                    assertEquals("MAINTENANCE", nextKind.nextDefaultKind(week)?.name)

                    account.databases.lock()
                    assertNull(weeklyProgress.awaitItem())
                    assertNull(awaitItem())
                }
            }
            assertNull(progress.observeThisWeek().first())
            assertNull(guides.observeWeeklyGuide(week).first())
            assertTrue(progress.completedRuns(week).isEmpty())
            assertNull(progress.frequencyAt(week))
            assertNull(progress.firstCountingWeek())
            assertNull(nextKind.nextDefaultKind(week))
        }

    private suspend fun merge(guide: WeeklyRunGuide) {
        assertEquals(DomainResult.Success(guide), guides.merge(guide))
    }

    private fun guide(
        userId: Id = checkNotNull(account.databases.currentUserId()),
        weekStart: LocalDate = week,
        frequency: Int = 3,
        runIds: Set<Id> = emptySet(),
    ): WeeklyRunGuide =
        WeeklyRunGuide(
            userId = userId,
            weekStart = weekStart,
            zoneId = RunFixtures.SEOUL,
            weeklyFrequency = frequency,
            axis = Axis.DISTANCE,
            slotKinds = WeeklyPlanner().slotKinds(frequency),
            recognizedRunIds = runIds,
            lowerStageSuggestedAt = null,
            createdAt = now,
            revision = 0,
            updatedAt = now,
        )

    private suspend fun seedStage(maxStage: Boolean = false) {
        val goal = Goal(Axis.DISTANCE, distanceMeters = if (maxStage) 12_100.0 else 4000.0)
        account.db.stageDao().upsertStage(
            StageState(
                userId = checkNotNull(account.databases.currentUserId()),
                currentStageNumber = if (maxStage) 30 else 3,
                reachedAt = now,
                axis = Axis.DISTANCE,
                maintenanceGoal = goal,
                challengeGoal = if (maxStage) null else Goal(Axis.DISTANCE, distanceMeters = 4300.0),
                targetPace = PaceRange(360.0, 420.0),
                ladderId = RunFixtures.LADDER_ID,
                firstStageNumber = 1,
                firstStageGoal = Goal(Axis.DISTANCE, distanceMeters = 3400.0),
                assessmentId = RunFixtures.runId(100),
                // 이 캐시를 다시 세거나 안내 대신 사용하면 테스트가 실패해야 한다.
                weeklyCompletedRuns = 99,
                belongingWeek = week.minusWeeks(1),
            ).toEntity(),
        )
    }

    private suspend fun seedRun(
        index: Int,
        kind: RunKind,
        startedAt: Instant,
    ) {
        val id = RunFixtures.runId(index)
        val baseRun =
            if (kind == RunKind.ASSESSMENT) {
                RunFixtures.freshAssessmentRun(id, startedAt)
            } else {
                RunFixtures.fullIntervalRun(id).copy(
                    kind = kind,
                    startedAt = startedAt,
                    start = RunFixtures.startSnapshot(id, kind, startedAt),
                )
            }
        val run =
            baseRun.copy(
                userId = checkNotNull(account.databases.currentUserId()),
                tracking = Tracking.empty().copy(endedAt = startedAt.plusSeconds(1800), completed = true),
                report = null,
                judgement =
                    Judgement(
                        if (kind == RunKind.CHALLENGE) JudgementStatus.PASSED else JudgementStatus.NOT_APPLICABLE,
                        startedAt.plusSeconds(1801),
                        promotionApplied = false,
                        stageRunRecognized = kind != RunKind.ASSESSMENT,
                    ),
            )
        account.db.runDao().upsertRun(run.toAggregate().run)
    }
}
