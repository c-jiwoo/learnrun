package com.learnrun.core.data.records

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.domain.common.Clock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.util.UUID

/** 서버 상태는 현재 계정 키 아래에만 보관한다. 계정 전환으로 다른 계정 행을 반환하지 않는다. */
class FakeMilestoneApi(
    private val databases: UserDatabaseProvider,
    private val clock: Clock,
) : MilestoneApi {
    private data class Account(
        val rows: MutableMap<String, MilestoneDto> = linkedMapOf(),
        val sequence: MutableMap<String, Long> = mutableMapOf(),
        val mutations: MutableMap<UUID, BatchItemResultDto> = mutableMapOf(),
        var next: Long = 0,
    )

    private val accounts = mutableMapOf<String, Account>()
    private val mutex = Mutex()

    override suspend fun list(
        cursor: String?,
        limit: Int,
    ): Response<MilestonePageDto> =
        mutex.withLock {
            val user = databases.currentUserId()?.toString() ?: return@withLock Response.error(401, "".toResponseBody())
            val state = accounts.getOrPut(user) { Account() }
            val from = cursor?.toLongOrNull() ?: 0
            val rows =
                state.rows.values
                    .filter {
                        state.sequence.getValue(
                            it.targetKey,
                        ) > from
                    }.sortedBy { state.sequence[it.targetKey] }
                    .take(limit)
            val next = rows.lastOrNull()?.let { state.sequence.getValue(it.targetKey) } ?: from
            Response.success(MilestonePageDto(rows, next.toString(), state.sequence.values.any { it > next }))
        }

    override suspend fun sync(body: MilestoneBatchDto): Response<BatchResultDto> =
        mutex.withLock {
            val opened = databases.current.value ?: return@withLock Response.error(401, "".toResponseBody())
            val user = opened.userId.toString()
            val state = accounts.getOrPut(user) { Account() }
            val results =
                body.items.map { mutation ->
                    state.mutations[mutation.mutationId]?.copy(status = "DUPLICATE") ?: run {
                        val key = mutation.create?.targetKey ?: requireNotNull(mutation.targetKey)
                        val old = state.rows[key]
                        val create = mutation.create
                        val row =
                            when (mutation.action) {
                                "CREATE" -> {
                                    old ?: requireNotNull(create).let {
                                        check(
                                            opened.database
                                                .runDao()
                                                .getRun(it.runId.toString())
                                                ?.userId == user,
                                        )
                                        MilestoneDto(
                                            it.id,
                                            key,
                                            it.catalogVersion,
                                            it.runId,
                                            it.cumulativeBeforeMeters,
                                            it.cumulativeAfterMeters,
                                            it.reachedAt,
                                            null,
                                            1,
                                            clock.now(),
                                        )
                                    }
                                }

                                "MARK_CELEBRATED" -> {
                                    requireNotNull(old).let {
                                        if (it.celebratedAt !=
                                            null
                                        ) {
                                            it
                                        } else {
                                            it.copy(
                                                celebratedAt = mutation.celebratedAt,
                                                revision = it.revision + 1,
                                                updatedAt = clock.now(),
                                            )
                                        }
                                    }
                                }

                                else -> {
                                    error("unknown milestone action")
                                }
                            }
                        val changed = old != row
                        if (changed) {
                            state.rows[key] = row
                            state.sequence[key] = ++state.next
                        }
                        BatchItemResultDto(
                            mutation.mutationId,
                            row.id,
                            if (changed) "APPLIED" else "DUPLICATE",
                            row.revision,
                            null,
                            row.updatedAt,
                            null,
                        ).also { state.mutations[mutation.mutationId] = it }
                    }
                }
            Response.success(BatchResultDto(results))
        }
}
