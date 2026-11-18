package com.learnrun.core.data.weeklyreport

import android.util.Log
import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.core.domain.weeklyreport.WeeklyReportRefresh
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * 018 [WeeklyReportRepository] 구현. 화면은 Room만 읽고, 서버 값은 001 [SyncCoordinator]의 마지막 성공 시각이 바뀔 때 이어 부르는 증분
 * 조회와 푸시로 연 주의 단건 조회로 채운다. 읽음 표시는 Room과 outbox를 같은 트랜잭션에 기록한다.
 */
class DefaultWeeklyReportRepository(
    private val databases: UserDatabaseProvider,
    private val api: WeeklyReportApi,
    private val syncCoordinator: SyncCoordinator,
    private val clock: Clock,
    scope: CoroutineScope,
    private val outbox: OutboxWriter,
) : WeeklyReportRepository {
    init {
        scope.launch {
            syncCoordinator
                .observeStatus()
                .mapNotNull { it.lastSucceededAt }
                .distinctUntilChanged()
                // 계정 DB가 닫히는 중이면 Room이 예외를 던진다. 다음 동기화 때 다시 받으므로 scope 밖으로 새지 않게 한다.
                .collect { quietly { syncChanges() } }
        }
    }

    override fun observeList(): Flow<List<WeeklyReportListItem>> =
        databases
            .observeAccount(flowOf(emptyList())) { db, _ ->
                db.weeklyReportDao().observeAll().map { rows -> rows.map { it.toListItem() } }
            }.distinctUntilChanged()

    override fun observe(weekStart: LocalDate): Flow<WeeklyReport?> =
        databases
            .observeAccount(flowOf(null)) { db, _ ->
                db.weeklyReportDao().observe(weekStart).map { it?.toDomain() }
            }.distinctUntilChanged()

    override suspend fun refresh(weekStart: LocalDate): WeeklyReportRefresh =
        try {
            when (val result = apiCall { api.getWeeklyReport(weekStart) }) {
                is DomainResult.Success -> {
                    if (store(result.value)) WeeklyReportRefresh.FOUND else WeeklyReportRefresh.FAILED
                }

                // 404(WEEKLY_REPORT_NOT_FOUND, 본문이 없으면 HTTP_404)만 없음으로 본다. 다른 4xx는 다시 시도할 수 있는 실패다.
                is DomainResult.Failure -> {
                    if (result.error.isNotFound()) WeeklyReportRefresh.MISSING else WeeklyReportRefresh.FAILED
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WeeklyReportRepository", "주간 리포트를 받지 못했어요: ${e.javaClass.simpleName}")
            WeeklyReportRefresh.FAILED
        }

    override suspend fun markRead(weekStart: LocalDate) {
        val now = clock.now()
        val result =
            databases.write { db, user ->
                db.withTransaction {
                    val changed = db.weeklyReportDao().markRead(weekStart, now) > 0
                    if (changed) {
                        outbox.registered(db, user, WeeklyReportReadMutation.entityId(weekStart), WeeklyReportReadMutation.TYPE) {
                            NetworkJson.json.encodeToString(
                                WeeklyReportReadPayload.serializer(),
                                WeeklyReportReadPayload(weekStart, it.value, now),
                            )
                        }
                    }
                    DomainResult.Success(changed)
                }
            }
        if ((result as? DomainResult.Success)?.value == true) syncCoordinator.requestSync(SyncReason.LOCAL_CHANGE)
    }

    override suspend fun syncChanges() {
        val userId = databases.currentUserId() ?: return
        var cursor =
            databases
                .currentOrNull()
                ?.syncCursorDao()
                ?.get(userId.toString(), STREAM)
                ?.cursor
        while (true) {
            val page =
                when (val result = apiCall { api.listWeeklyReportChanges(cursor) }) {
                    is DomainResult.Success -> result.value
                    is DomainResult.Failure -> return
                }
            // 하나라도 저장하지 못하면 이 페이지 cursor를 올리지 않고 멈춘다. 다음 증분 조회가 같은 페이지부터 다시 받는다.
            val stored = page.items.map { store(it) }
            if (!stored.all { it }) return
            databases.write { db, _ ->
                db.syncCursorDao().upsert(SyncCursorEntity(userId.toString(), STREAM, page.nextCursor, null))
                DomainResult.Success(Unit)
            }
            if (!page.hasMore || page.items.isEmpty()) break
            cursor = page.nextCursor
        }
    }

    // 저장했거나 더 새 값이 이미 있으면 true. Room 오류·계정 DB 없음이면 false다.
    private suspend fun store(dto: WeeklyReportViewDto): Boolean {
        val entity = dto.toEntity()
        return try {
            databases.write { db, _ -> DomainResult.Success(db.weeklyReportDao().upsertIfNewer(entity)) } is DomainResult.Success
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WeeklyReportRepository", "주간 리포트를 저장하지 못했어요: ${e.javaClass.simpleName}")
            false
        }
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("WeeklyReportRepository", "주간 리포트를 받지 못했어요: ${e.javaClass.simpleName}")
        }
    }

    private fun DomainError.isNotFound(): Boolean = this is DomainError.Validation && code in NOT_FOUND_CODES

    private companion object {
        const val STREAM = "weekly-reports"
        val NOT_FOUND_CODES = setOf("WEEKLY_REPORT_NOT_FOUND", "HTTP_404")
    }
}
