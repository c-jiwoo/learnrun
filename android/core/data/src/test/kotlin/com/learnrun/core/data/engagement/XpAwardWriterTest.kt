package com.learnrun.core.data.engagement

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.engagement.XpAwardSource
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T016: 판정 확정 직후 PROVISIONAL 행, 서버 행을 받으면 CONFIRMED(research R1).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class XpAwardWriterTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T03:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
    private lateinit var db: LearnRunDatabase
    private lateinit var store: XpAwardStore
    private lateinit var writer: XpAwardWriter

    private val run: RunRecord =
        SampleRunGenerator
            .generate(SampleScenario.MAINTENANCE, 12L, clock, owner)
            .runs
            .single { it.kind == RunKind.MAINTENANCE }
            .let { it.copy(tracking = it.tracking.copy(completed = true)) }

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        store = XpAwardStore()
        writer = XpAwardWriter(store, SequentialIds(), clock)
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `판정이 확정되면 PROVISIONAL 행 하나를 만들고 다시 불러도 늘지 않는다`() =
        runTest {
            writer.record(db, run, measurement = null)
            writer.record(db, run, measurement = null)

            val row = db.xpAwardDao().byRun(owner.toString(), run.id.toString())!!
            assertEquals(XpAwardSource.PROVISIONAL, row.source)
            assertEquals(10, row.amount)
            assertEquals(clock.now(), row.earnedAt)
        }

    @Test
    fun `미완료 run은 행을 만들지 않는다`() =
        runTest {
            writer.record(db, run.copy(tracking = run.tracking.copy(completed = false)), measurement = null)

            assertNull(db.xpAwardDao().byRun(owner.toString(), run.id.toString()))
        }

    @Test
    fun `서버 행을 받으면 CONFIRMED로 바꾸고 서버 id를 쓴다`() =
        runTest {
            writer.record(db, run, measurement = null)

            val result = store.applyServer(db, owner, server(amount = 10))

            assertEquals(XpAwardStore.MergeResult.CONFIRMED, result)
            val row = db.xpAwardDao().byRun(owner.toString(), run.id.toString())!!
            assertEquals(XpAwardSource.CONFIRMED, row.source)
            assertEquals(SERVER_ID.toString(), row.id)
            assertEquals(3L, row.revision)
        }

    @Test
    fun `값이 다르면 서버 값으로 바꾸고 불일치를 알린다`() =
        runTest {
            writer.record(db, run, measurement = null)

            val result = store.applyServer(db, owner, server(amount = 20))

            assertEquals(XpAwardStore.MergeResult.CORRECTED, result)
            assertEquals(20, db.xpAwardDao().byRun(owner.toString(), run.id.toString())!!.amount)
        }

    @Test
    fun `서버 행이 먼저 오면 바로 CONFIRMED이고 뒤늦은 판정 확정은 행을 바꾸지 않는다`() =
        runTest {
            assertEquals(XpAwardStore.MergeResult.INSERTED, store.applyServer(db, owner, server(amount = 10)))

            writer.record(db, run, measurement = null)

            val row = db.xpAwardDao().byRun(owner.toString(), run.id.toString())!!
            assertEquals(XpAwardSource.CONFIRMED, row.source)
            assertEquals(SERVER_ID.toString(), row.id)
            assertEquals(XpAwardStore.MergeResult.UNCHANGED, store.applyServer(db, owner, server(amount = 10)))
        }

    private fun server(amount: Int) =
        XpAwardDto(
            id = SERVER_ID,
            runId = run.id.value,
            runKind = "MAINTENANCE",
            lines =
                if (amount == 10) {
                    listOf(XpLineDto("MAINTENANCE_COMPLETE", 10))
                } else {
                    listOf(XpLineDto("MAINTENANCE_COMPLETE", 10), XpLineDto("CHALLENGE_PASS_BONUS", 10))
                },
            amount = amount,
            belongingWeek = run.start.belongingWeek,
            ruleVersion = "1.0.0",
            earnedAt = Instant.parse("2026-10-22T03:00:05Z"),
            revision = 3,
            updatedAt = Instant.parse("2026-10-22T03:00:05Z"),
        )

    private class SequentialIds : IdGenerator {
        private var next = 0

        override fun newId(): Id = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(++next)))
    }

    private companion object {
        val SERVER_ID: UUID = UUID.fromString("22222222-2222-4222-8222-222222222222")
    }
}
