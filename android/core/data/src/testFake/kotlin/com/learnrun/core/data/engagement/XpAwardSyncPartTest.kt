package com.learnrun.core.data.engagement

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.domain.engagement.XpAwardSource
import com.learnrun.core.domain.model.Id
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
import java.time.ZoneId
import java.util.UUID

// T024: 서버 확정 XP 행을 cursor 이후부터 받아 반영하고, 다시 돌아도 행이 늘지 않는다(FR-004).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class XpAwardSyncPartTest {
    private val now = Instant.parse("2026-10-22T03:00:00Z")
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private val api = FakeEngagementApi(FixedClock(now, ZoneId.of("Asia/Seoul")))
    private lateinit var db: LearnRunDatabase

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `확정 행을 받아 CONFIRMED로 넣고 cursor 이후만 다시 받는다`() =
        runTest {
            val part = XpAwardSyncPart(api, XpAwardStore())
            val first = UUID.randomUUID()
            api.confirmAward(award(first))

            part.sync(db, owner)
            part.sync(db, owner)

            assertEquals(XpAwardSource.CONFIRMED, db.xpAwardDao().byRun(owner.toString(), first.toString())!!.source)
            assertEquals("1", db.syncCursorDao().get(owner.toString(), "engagement_xp_awards")!!.cursor)

            val second = UUID.randomUUID()
            api.confirmAward(award(second))
            part.sync(db, owner)

            assertEquals(10, db.xpAwardDao().byRun(owner.toString(), second.toString())!!.amount)
            assertEquals("2", db.syncCursorDao().get(owner.toString(), "engagement_xp_awards")!!.cursor)
        }

    private fun award(runId: UUID) =
        XpAwardDto(
            id = UUID.randomUUID(),
            runId = runId,
            runKind = "MAINTENANCE",
            lines = listOf(XpLineDto("MAINTENANCE_COMPLETE", 10)),
            amount = 10,
            belongingWeek = LocalDate.parse("2026-10-19"),
            ruleVersion = "1.0.0",
            earnedAt = now,
            revision = 0,
            updatedAt = now,
        )
}
