package com.learnrun.core.data.records

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.math.BigDecimal
import java.time.ZoneId
import java.util.UUID

/** 서버의 append-only·HC first-wins 규칙을 계정별로 보관한다. */
class FakeWeightApi(
    private val databases: UserDatabaseProvider,
    private val clock: Clock,
) : WeightApi,
    AccountScopedWeightApi {
    private data class Account(
        val rows: MutableMap<UUID, WeightDto> = linkedMapOf(),
        val sequence: MutableMap<UUID, Long> = mutableMapOf(),
        val mutations: MutableMap<UUID, Pair<WeightCreateDto, BatchItemResultDto>> = mutableMapOf(),
        var next: Long = 0,
    )

    private val accounts = mutableMapOf<UUID, Account>()
    private val mutex = Mutex()

    override fun forAccount(userId: Id): WeightApi =
        object : WeightApi {
            override suspend fun sync(body: WeightBatchDto): Response<BatchResultDto> = syncFor(userId, body)

            override suspend fun list(
                cursor: String?,
                limit: Int,
            ): Response<WeightPageDto> = listFor(userId, cursor, limit)
        }

    override suspend fun sync(body: WeightBatchDto): Response<BatchResultDto> = syncFor(null, body)

    private suspend fun syncFor(
        expected: Id?,
        body: WeightBatchDto,
    ): Response<BatchResultDto> =
        mutex.withLock {
            val user = databases.currentUserId()?.value ?: return@withLock Response.error(401, "".toResponseBody())
            if (expected != null && expected.value != user) return@withLock Response.error(401, "".toResponseBody())
            val state = accounts.getOrPut(user) { Account() }
            if (body.contractVersion != "1.0.0" || body.items.size !in 1..100) return@withLock Response.error(400, "".toResponseBody())
            val results =
                body.items.map { mutation ->
                    val input = mutation.record
                    val previous = state.mutations[mutation.mutationId]
                    val old =
                        state.rows[input.id] ?: state.rows.values.firstOrNull {
                            input.source == WeightRecordSource.HEALTH_CONNECT && it.source == input.source &&
                                it.externalRecordId == input.externalRecordId
                        }
                    val valid =
                        runCatching {
                            val manual =
                                input.source == WeightRecordSource.MANUAL &&
                                    input.entryPoint != WeightEntryPoint.HEALTH_CONNECT && input.externalRecordId == null &&
                                    BigDecimal.valueOf(input.weightKg).stripTrailingZeros().scale() <= 1
                            val healthConnect =
                                input.source == WeightRecordSource.HEALTH_CONNECT &&
                                    input.entryPoint == WeightEntryPoint.HEALTH_CONNECT && !input.externalRecordId.isNullOrEmpty() &&
                                    input.externalRecordId.length <= 256
                            input.weightKg.isFinite() && input.weightKg in 30.0..200.0 &&
                                input.localDate == input.measuredAt.atZone(ZoneId.of(input.zoneId)).toLocalDate() &&
                                !input.measuredAt.isAfter(clock.now().plusSeconds(300)) && (manual || healthConnect)
                        }.getOrDefault(false)
                    when {
                        previous != null -> {
                            if (previous.first ==
                                input
                            ) {
                                previous.second.copy(status = "DUPLICATE")
                            } else {
                                result(mutation, "CONFLICT")
                            }
                        }

                        !valid -> {
                            result(mutation, "REJECTED")
                        }

                        old != null && old.id == input.id && old.create() != input -> {
                            result(mutation, "CONFLICT")
                        }

                        old != null -> {
                            result(mutation, "DUPLICATE", old).also { state.mutations[mutation.mutationId] = input to it }
                        }

                        else -> {
                            val row =
                                WeightDto(
                                    input.id,
                                    input.measuredAt,
                                    input.zoneId,
                                    input.localDate,
                                    input.weightKg,
                                    input.source,
                                    input.entryPoint,
                                    input.externalRecordId,
                                    user,
                                    clock.now(),
                                    1,
                                    clock.now(),
                                )
                            state.rows[row.id] = row
                            state.sequence[row.id] = ++state.next
                            result(mutation, "APPLIED", row).also { state.mutations[mutation.mutationId] = input to it }
                        }
                    }
                }
            Response.success(BatchResultDto(results))
        }

    override suspend fun list(
        cursor: String?,
        limit: Int,
    ): Response<WeightPageDto> = listFor(null, cursor, limit)

    private suspend fun listFor(
        expected: Id?,
        cursor: String?,
        limit: Int,
    ): Response<WeightPageDto> =
        mutex.withLock {
            val user = databases.currentUserId()?.value ?: return@withLock Response.error(401, "".toResponseBody())
            if (expected != null && expected.value != user) return@withLock Response.error(401, "".toResponseBody())
            val state = accounts.getOrPut(user) { Account() }
            val prefix = "$user:"
            if (cursor != null && !cursor.startsWith(prefix)) return@withLock Response.error(410, "".toResponseBody())
            val from = cursor?.removePrefix(prefix)?.toLongOrNull() ?: 0
            val rows =
                state.rows.values
                    .filter { state.sequence.getValue(it.id) > from }
                    .sortedBy { state.sequence[it.id] }
                    .take(limit)
            val next = rows.lastOrNull()?.let { state.sequence.getValue(it.id) } ?: from
            Response.success(WeightPageDto(rows, "$prefix$next", state.sequence.values.any { it > next }))
        }

    private fun result(
        m: WeightMutationDto,
        status: String,
        row: WeightDto? = null,
    ) = BatchItemResultDto(m.mutationId, row?.id ?: m.record.id, status, row?.revision, null, row?.updatedAt, null)

    private fun WeightDto.create() = WeightCreateDto(id, measuredAt, zoneId, localDate, weightKg, source, entryPoint, externalRecordId)
}
