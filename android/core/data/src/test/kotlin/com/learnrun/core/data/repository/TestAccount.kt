package com.learnrun.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.runBlocking

/** in-memory Room DB 하나를 계정 DB로 열어 둔 provider. repository·sync 테스트가 같이 쓴다. */
class TestAccount private constructor(
    val databases: UserDatabaseProvider,
    val userId: Id,
) {
    val db: LearnRunDatabase get() = databases.require()

    /** [table]에 [event]가 일어나면 실패하는 trigger를 건다. 트랜잭션이 통째로 되돌아가는지 볼 때 쓴다. */
    fun failOn(
        table: String,
        event: String = "INSERT",
        condition: String? = null,
    ) {
        val whenClause = condition?.let { "WHEN $it" }.orEmpty()
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_${table}_${event.lowercase()} BEFORE $event ON $table $whenClause " +
                "BEGIN SELECT RAISE(ABORT, 'test failure'); END",
        )
    }

    fun clearFailures(
        table: String,
        event: String = "INSERT",
    ) {
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS fail_${table}_${event.lowercase()}")
    }

    suspend fun outbox(): List<OutboxEntity> = db.outboxDao().listAll()

    fun close() = runBlocking { databases.lock() }

    companion object {
        fun open(userId: Id = RunFixtures.USER_ID): TestAccount {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val provider =
                UserDatabaseProvider(context) { ctx, _ ->
                    Room.inMemoryDatabaseBuilder(ctx, LearnRunDatabase::class.java).allowMainThreadQueries().build()
                }
            runBlocking { provider.open(userId) }
            return TestAccount(provider, userId)
        }
    }
}
