package com.learnrun.core.data.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy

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

    /** 문구를 받지 않는 동의 저장소. 버전 비교 없이 효력을 계산한다. */
    fun consents(
        outbox: OutboxWriter,
        clock: Clock,
        ids: IdGenerator,
    ): ConsentRepositoryImpl = ConsentRepositoryImpl(databases, outbox, clock, ids, ConsentDocumentStore(NO_NETWORK))

    fun close() = runBlocking { databases.lock() }

    companion object {
        // 문구 요청을 보내면 안 되는 테스트용 api.
        private val NO_NETWORK: FoundationApi =
            Proxy.newProxyInstance(FoundationApi::class.java.classLoader, arrayOf(FoundationApi::class.java)) { _, method, _ ->
                throw UnsupportedOperationException(method.name)
            } as FoundationApi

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
