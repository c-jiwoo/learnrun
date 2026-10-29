package com.learnrun.core.data.feedback

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/** 계정 삭제 시 실제 Room 파일·피드백·반응·outbox를 없애고 다른 계정은 보존한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FeedbackAccountStorageTest {
    // Windows Robolectric 임시 경로가 길어지지 않게 테스트 이름은 짧게 둔다.
    @Test
    fun deleteAccount() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val provider =
                UserDatabaseProvider(context) { ctx, name ->
                    Room.databaseBuilder(ctx, LearnRunDatabase::class.java, name).allowMainThreadQueries().build()
                }
            val owner = Id(UUID.randomUUID())
            val other = Id(UUID.randomUUID())
            val run = RunFixtures.fullIntervalRun()
            val outbox = OutboxWriter(SeededIdGenerator(10068))
            try {
                for (user in listOf(owner, other)) {
                    val db = provider.open(user)
                    db.runDao().upsertAggregate(run.copy(userId = user).toAggregate())
                    db.feedbackDao().upsertResult(
                        FeedbackEntity(
                            run.id.toString(),
                            FeedbackStatusCode.GENERATED,
                            listOf("잘 달렸어요."),
                            true,
                            null,
                            null,
                            0,
                            RunFixtures.START,
                        ),
                    )
                    db.feedbackDao().insertReactionIfAbsent(FeedbackReactionEntity(run.id.toString(), RunFixtures.START, null, null))
                    outbox.registered(db, user, run.id, "feedback-reaction") { "{}" }
                }
                provider.delete(owner)
                assertFalse(context.getDatabasePath(UserDatabaseProvider.fileName(owner)).exists())
                val empty = provider.open(owner)
                assertNull(empty.feedbackDao().getResult(run.id.toString()))
                assertNull(empty.feedbackDao().getReaction(run.id.toString()))
                assertEquals(0, empty.outboxDao().listAll().size)

                val kept = provider.open(other)
                assertEquals(FeedbackStatusCode.GENERATED, kept.feedbackDao().getResult(run.id.toString())?.status)
                assertEquals(RunFixtures.START, kept.feedbackDao().getReaction(run.id.toString())?.resultOpenedAt)
                assertEquals(1, kept.outboxDao().listAll().size)
            } finally {
                provider.delete(owner)
                provider.delete(other)
            }
        }
}
