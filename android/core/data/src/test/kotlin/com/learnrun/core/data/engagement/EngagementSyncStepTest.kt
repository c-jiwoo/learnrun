package com.learnrun.core.data.engagement

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EngagementSyncStepTest {
    private val userId = Id(UUID.fromString("11111111-1111-4111-8111-111111111111"))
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
    fun `하위 단계를 XP 주 결과 설정 발송 기록 순서로 부르고 실패한 단계만 건너뛴다`() =
        runTest {
            val called = mutableListOf<EngagementSyncOrder>()
            val parts =
                setOf(
                    part(EngagementSyncOrder.REMINDER_LOGS, called),
                    part(EngagementSyncOrder.STREAK_WEEKS, called, fail = true),
                    part(EngagementSyncOrder.XP_AWARDS, called),
                    part(EngagementSyncOrder.NOTIFICATION_SETTINGS, called),
                )

            EngagementSyncStep(parts).run(db, userId)

            assertEquals(EngagementSyncOrder.entries.toList(), called)
        }

    private fun part(
        order: EngagementSyncOrder,
        called: MutableList<EngagementSyncOrder>,
        fail: Boolean = false,
    ) = object : EngagementSyncPart {
        override val order = order

        override suspend fun sync(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            called += order
            if (fail) error("boom")
        }
    }
}
