package com.learnrun.core.data.engagement

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.domain.engagement.StreakWeekSyncState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.engagement.FakeWeeklyProgressReader
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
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

// T033: 판정 결과를 Room에 남기고, 서버가 run 부족으로 돌려보낸 주는 다시 보내며, 새 기기는 서버 주 결과로 현재 값을 다시 센다(research R3).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StreakEvaluatorTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val week1 = LocalDate.parse("2026-10-12")
    private val week2 = week1.plusWeeks(1)
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val clock = FixedClock(noon(week2.plusDays(2)), zone)
    private val reader = FakeWeeklyProgressReader(firstWeek = week1)
    private lateinit var db: LearnRunDatabase

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        reader.setFrequency(week1, 3)
        reader.setFrequency(week2, 3)
        repeat(3) { reader.addRun(week1, Id(UUID.randomUUID())) }
        repeat(2) { reader.addRun(week2, Id(UUID.randomUUID())) }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `판정 확정 처리가 끝나면 늘어난 현재 연속 수가 Room에 있다`() =
        runTest {
            val evaluator = StreakEvaluator(reader, clock)
            evaluator.evaluate(db, owner)
            assertEquals(1, db.streakDao().state(owner.toString())!!.currentStreak)

            reader.addRun(week2, Id(UUID.randomUUID()))
            evaluator.evaluate(db, owner)

            val state = db.streakDao().state(owner.toString())!!
            assertEquals(2, state.currentStreak)
            assertEquals(2, state.bestStreak)
            assertEquals(3, state.thisWeekCompleted)
            assertEquals(3, state.thisWeekFrequency)
        }

    @Test
    fun `서버가 run 부족으로 돌려보낸 주는 PENDING_SERVER로 두고 다음 동기화에 다시 보낸다`() =
        runTest {
            val api = RejectingApi()
            StreakEvaluator(reader, clock).evaluate(db, owner)
            val part = StreakSyncPart(api, StreakEvaluator(reader, clock))

            part.sync(db, owner)
            assertEquals(
                StreakWeekSyncState.PENDING_SERVER,
                db
                    .streakDao()
                    .weeks(owner.toString())
                    .single { it.weekStart == week1 }
                    .syncState,
            )

            api.reject = false
            part.sync(db, owner)
            assertEquals(
                StreakWeekSyncState.SYNCED,
                db
                    .streakDao()
                    .weeks(owner.toString())
                    .single { it.weekStart == week1 }
                    .syncState,
            )
            assertEquals(2, api.batches)
        }

    @Test
    fun `새 기기는 서버 주 결과와 최고 기록을 받아 현재 연속 수를 다시 센다`() =
        runTest {
            val api = FakeEngagementApi(clock)
            // 다른 기기가 올려 둔 결과.
            val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LearnRunDatabase::class.java).build()
            StreakEvaluator(reader, clock).evaluate(other, owner)
            StreakSyncPart(api, StreakEvaluator(reader, clock)).sync(other, owner)
            other.close()

            val restoredReader = FakeWeeklyProgressReader(firstWeek = week1)
            restoredReader.setFrequency(week2, 3)
            StreakSyncPart(api, StreakEvaluator(restoredReader, clock)).sync(db, owner)

            val state = db.streakDao().state(owner.toString())!!
            assertEquals(1, state.currentStreak)
            assertEquals(1, state.bestStreak)
            assertEquals(
                true,
                db
                    .streakDao()
                    .weeks(owner.toString())
                    .single { it.weekStart == week1 }
                    .success,
            )
        }

    private fun noon(date: LocalDate): Instant = LocalDateTime.of(date, LocalTime.NOON).atZone(zone).toInstant()

    /** 처음에는 모든 성공 주를 RUNS_NOT_SYNCED로 돌려보내고, [reject]를 끄면 FakeEngagementApi처럼 합친다. */
    private inner class RejectingApi(
        private val delegate: FakeEngagementApi = FakeEngagementApi(clock),
    ) : EngagementApi by delegate {
        var reject = true
        var batches = 0

        override suspend fun syncStreakWeeks(body: StreakWeekBatchDto): retrofit2.Response<StreakWeekBatchResultDto> {
            batches++
            if (!reject) return delegate.syncStreakWeeks(body)
            val results =
                body.weeks.map {
                    StreakWeekResultDto(
                        it.weekStart,
                        if (it.success ==
                            true
                        ) {
                            "RUNS_NOT_SYNCED"
                        } else {
                            "MERGED"
                        },
                        null,
                    )
                }
            return retrofit2.Response.success(StreakWeekBatchResultDto(results, body.bestStreak))
        }
    }
}
