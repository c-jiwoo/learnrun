package com.learnrun.core.data.engagement

import android.util.Log
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.engagement.XpAwardStore.Companion.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.domain.engagement.XpAward
import com.learnrun.core.domain.engagement.XpRepository
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** 012 XP 조회(FR-005). 누적 XP는 행 합계이고 별도 합계 열을 두지 않는다(data-model 1절). */
@Singleton
class DefaultXpRepository
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
    ) : XpRepository {
        override fun observeRunAward(runId: Id): Flow<XpAward?> =
            databases
                .observeAccount(flowOf(null)) { db, userId ->
                    db.xpAwardDao().observeByRun(userId.toString(), runId.toString()).map { it?.toDomain() }
                }.distinctUntilChanged()

        override fun observeTotal(): Flow<Int> =
            databases
                .observeAccount(flowOf(0)) { db, userId -> db.xpAwardDao().observeTotal(userId.toString()) }
                .distinctUntilChanged()

        override fun observeAwards(week: LocalDate?): Flow<List<XpAward>> =
            databases
                .observeAccount(flowOf(emptyList())) { db, userId ->
                    val dao = db.xpAwardDao()
                    val rows = week?.let { dao.observeWeek(userId.toString(), it) } ?: dao.observeAll(userId.toString())
                    rows.map { list -> list.map { it.toDomain() } }
                }.distinctUntilChanged()
    }

/**
 * 서버가 확정한 XP 행을 cursor 이후부터 받아 같은 run의 임시 행을 확정한다(research R1, T024). 012 동기화의 첫 단계다.
 * 410 CURSOR_EXPIRED면 처음부터 다시 받는다. 받은 행은 [XpAwardStore.applyServer]가 멱등으로 반영한다.
 */
class XpAwardSyncPart
    @Inject
    constructor(
        private val api: EngagementApi,
        private val store: XpAwardStore,
    ) : EngagementSyncPart {
        override val order = EngagementSyncOrder.XP_AWARDS

        override suspend fun sync(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val cursors = db.syncCursorDao()
            var cursor = cursors.get(userId.toString(), STREAM)?.cursor
            repeat(MAX_PAGES) {
                val response = api.listXpAwards(cursor)
                if (response.code() == GONE) {
                    cursors.delete(userId.toString(), STREAM)
                    cursor = null
                    return@repeat
                }
                val page = response.body()
                if (!response.isSuccessful || page == null) {
                    Log.w(TAG, "xp-awards ${response.code()}")
                    return
                }
                page.items.forEach { store.applyServer(db, userId, it) }
                cursors.upsert(SyncCursorEntity(userId.toString(), STREAM, page.nextCursor, null))
                cursor = page.nextCursor
                if (!page.hasMore) return
            }
        }

        private companion object {
            const val TAG = "XpAwardSync"
            const val STREAM = "engagement_xp_awards"
            const val GONE = 410
            const val MAX_PAGES = 50
        }
    }
