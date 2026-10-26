package com.learnrun.core.data.engagement

import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.engagement.FakeWeeklyProgressReader
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

// T034: 홈 목표 달성 카드는 이번 주 목표를 채웠고 그 주에 아직 안 보였을 때만 띄운다(FR-025, research R17).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GoalCardStateTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val week = LocalDate.parse("2026-10-19")
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val clock = FixedClock(noon(week.plusDays(2)), zone)
    private val reader = FakeWeeklyProgressReader(firstWeek = week)
    private lateinit var databases: UserDatabaseProvider
    private lateinit var repository: DefaultStreakRepository

    @Before
    fun setUp() =
        runBlocking {
            databases = UserDatabaseProvider(ApplicationProvider.getApplicationContext())
            databases.open(owner)
            reader.setFrequency(week, 3)
            reader.setFrequency(week.plusWeeks(1), 3)
            repository = DefaultStreakRepository(databases, StreakEvaluator(reader, clock), clock)
        }

    @After
    fun tearDown() = runBlocking { databases.delete(owner) }

    @Test
    fun `목표 전에는 띄우지 않고 세 번째 run 뒤 한 번만 띄운다`() =
        runBlocking {
            repeat(2) { reader.addRun(week, Id(UUID.randomUUID())) }
            repository.evaluateNow(com.learnrun.core.domain.engagement.EvaluateReason.RUN_FINALIZED)
            assertEquals(false, repository.observe().first().goalCardPending)

            reader.addRun(week, Id(UUID.randomUUID()))
            repository.evaluateNow(com.learnrun.core.domain.engagement.EvaluateReason.RUN_FINALIZED)
            val reached = repository.observe().first()
            assertEquals(true, reached.thisWeekSuccess)
            assertEquals(true, reached.goalCardPending)

            repository.markGoalCardShown(week)
            assertEquals(false, repository.observe().first().goalCardPending)

            // 네 번째 run에도 다시 띄우지 않는다.
            reader.addRun(week, Id(UUID.randomUUID()))
            repository.evaluateNow(com.learnrun.core.domain.engagement.EvaluateReason.RUN_FINALIZED)
            assertEquals(false, repository.observe().first().goalCardPending)
        }

    @Test
    fun `다음 주 목표를 채우면 다시 띄운다`() =
        runBlocking {
            repeat(3) { reader.addRun(week, Id(UUID.randomUUID())) }
            repository.evaluateNow(com.learnrun.core.domain.engagement.EvaluateReason.RUN_FINALIZED)
            repository.markGoalCardShown(week)

            clock.advance(java.time.Duration.ofDays(6))
            repeat(3) { reader.addRun(week.plusWeeks(1), Id(UUID.randomUUID())) }
            repository.evaluateNow(com.learnrun.core.domain.engagement.EvaluateReason.DATE_CHANGED)

            val next = repository.observe().first()
            assertEquals(week.plusWeeks(1), next.thisWeekStart)
            assertEquals(true, next.goalCardPending)
            assertEquals(2, next.currentStreak)
        }

    private fun noon(date: LocalDate): Instant = LocalDateTime.of(date, LocalTime.NOON).atZone(zone).toInstant()
}
