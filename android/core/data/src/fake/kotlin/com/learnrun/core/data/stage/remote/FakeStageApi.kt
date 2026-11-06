@file:UseSerializers(UuidSerializer::class)

package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.FakeServerStore
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.UuidSerializer
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.JourneyLadderInput
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.LadderIds
import com.learnrun.core.domain.stage.model.LadderSource
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.encodeToJsonElement
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/**
 * 004 wire 동작을 재현하는 fake. 참조는 로컬 Room이 아니라 계정에 연결된 FoundationApi에서 읽는다.
 * 서버의 전체 규칙 검증을 대신하지 않는다.
 * [store]가 있으면 계정별 사다리·주간 가이드·mutation 영수증을 동기화 호출마다 파일에 남기고 만들 때 읽어 온다(S15P31E104-342).
 */
class FakeStageApi(
    private val currentUserId: () -> Id?,
    private val foundationForAccount: (Id) -> FoundationApi?,
    private val clock: Clock,
    private val store: FakeServerStore? = null,
) : StageApi {
    private data class Receipt(
        val body: JsonElement,
        val successful: MutableMap<Int, BatchItemResultDto> = mutableMapOf(),
    )

    private data class Account(
        val ladders: MutableMap<UUID, StageLadderDto> = linkedMapOf(),
        val guides: MutableMap<LocalDate, WeeklyRunGuideDto> = sortedMapOf(),
        val receipts: MutableMap<Pair<String, UUID>, Receipt> = mutableMapOf(),
    )

    @Serializable
    private data class StoredReceipt(
        val scope: String,
        val mutationId: UUID,
        val body: JsonElement,
        val successful: Map<Int, BatchItemResultDto>,
    )

    @Serializable
    private data class StoredAccount(
        val userId: UUID,
        val ladders: List<StageLadderDto>,
        val guides: List<WeeklyRunGuideDto>,
        val receipts: List<StoredReceipt>,
    )

    @Serializable
    private data class StoredState(
        val accounts: List<StoredAccount>,
    )

    private val accounts = mutableMapOf<Id, Account>()
    private val mutex = Mutex()

    init {
        restore()
        // 001 US7 기록 초기화. fake는 한 계정만 쓰므로 저장한 사다리·주간 가이드·영수증을 모두 비운다.
        store?.onDataReset {
            mutex.withLock {
                accounts.clear()
                persist()
            }
        }
    }

    /** [store] 파일을 다시 읽어 메모리 상태를 바꾼다. 015 반영 모드 되돌리기 뒤에 부른다. 파일이 없으면 그대로 둔다. */
    suspend fun reload() = mutex.withLock { restore() }

    private fun restore() {
        val state = store?.read(STORE_NAME, StoredState.serializer()) ?: return
        accounts.clear()
        state.accounts.forEach { stored ->
            val account = account(Id(stored.userId))
            stored.ladders.forEach { account.ladders[it.id] = it }
            stored.guides.forEach { account.guides[it.weekStart] = it }
            stored.receipts.forEach {
                account.receipts[it.scope to it.mutationId] = Receipt(it.body, it.successful.toMutableMap())
            }
        }
    }

    /** 지연 호출은 지정 계정이 여전히 활성일 때만 실행한다. */
    fun forAccount(userId: Id): StageApi =
        object : StageApi {
            override suspend fun listLadders() = ladders(userId)

            override suspend fun syncLadders(body: StageLadderBatchDto) = this@FakeStageApi.syncLadders(userId, body)

            override suspend fun listWeeklyGuides(
                from: LocalDate?,
                to: LocalDate?,
            ) = guides(userId, from, to)

            override suspend fun syncWeeklyGuides(body: WeeklyRunGuideBatchDto) = syncGuides(userId, body)
        }

    override suspend fun listLadders() = ladders(currentUserId())

    private suspend fun ladders(user: Id?): Response<StageLadderPageDto> =
        mutex.withLock {
            if (!authenticated(user)) return@withLock failure(401, "UNAUTHORIZED")
            Response.success(StageLadderPageDto(account(requireNotNull(user)).ladders.values.sortedBy { it.appliedAt }))
        }

    override suspend fun listWeeklyGuides(
        from: LocalDate?,
        to: LocalDate?,
    ) = guides(currentUserId(), from, to)

    private suspend fun guides(
        user: Id?,
        from: LocalDate?,
        to: LocalDate?,
    ): Response<WeeklyRunGuidePageDto> =
        mutex.withLock {
            if (!authenticated(user)) return@withLock failure(401, "UNAUTHORIZED")
            val end =
                to ?: clock
                    .now()
                    .atZone(java.time.ZoneOffset.UTC)
                    .toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val start = from ?: end.minusWeeks(11)
            if (start.dayOfWeek != DayOfWeek.MONDAY || end.dayOfWeek != DayOfWeek.MONDAY ||
                start > end || ChronoUnit.WEEKS.between(start, end) >= 53
            ) {
                return@withLock failure(422, "VALIDATION_ERROR")
            }
            Response.success(
                WeeklyRunGuidePageDto(account(requireNotNull(user)).guides.values.filter { it.weekStart in start..end }),
            )
        }

    override suspend fun syncLadders(body: StageLadderBatchDto) = syncLadders(currentUserId(), body)

    private suspend fun syncLadders(
        user: Id?,
        body: StageLadderBatchDto,
    ): Response<BatchResultDto> =
        mutex.withLock {
            if (!authenticated(user)) return@withLock failure(401, "UNAUTHORIZED")
            val owner = requireNotNull(user)
            val now = clock.now()
            if (body.items.size !in 1..20 ||
                body.items.any { it.withMetadata(owner, 0, now).toDomain(owner) is DomainResult.Failure }
            ) {
                return@withLock failure(422, "VALIDATION_ERROR")
            }
            val state = account(owner)
            val payload = NetworkJson.json.encodeToJsonElement(body)
            val receipt =
                receipt(state, "ladders", body.mutationId, payload)
                    ?: return@withLock failure(409, "MUTATION_CONFLICT")
            val remote = foundationForAccount(owner) ?: return@withLock failure(503, "REFERENCE_UNAVAILABLE")
            val foundation =
                remote.getFoundation().body()
                    ?: return@withLock failure(503, "REFERENCE_UNAVAILABLE")
            val basisRuns =
                if (body.items.any { it.source in RUN_SOURCES }) {
                    remoteRuns(remote) ?: return@withLock failure(503, "REFERENCE_UNAVAILABLE")
                } else {
                    emptyMap()
                }
            if (!authenticated(owner)) return@withLock failure(401, "UNAUTHORIZED")
            val results =
                body.items.mapIndexed { index, item ->
                    receipt.successful[index]?.copy(status = "DUPLICATE") ?: run {
                        val old = state.ladders[item.id]
                        val foreign = accounts.any { (key, value) -> key != owner && item.id in value.ladders }
                        val result =
                            when {
                                foreign -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                old != null && old.toCreateDto() != item -> {
                                    rejected(
                                        body.mutationId,
                                        item.id,
                                        "REVISION_CONFLICT",
                                        "CONFLICT",
                                        JsonObject(mapOf("server" to NetworkJson.json.encodeToJsonElement(old))),
                                    )
                                }

                                old != null -> {
                                    success(body.mutationId, item.id, old.revision, old.updatedAt, "DUPLICATE")
                                }

                                // 2.0.0: 배포 첫날부터 stage-1.x 사다리 생성과 RECORD 축은 받지 않는다.
                                !matchesRules(item, owner) -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                item.source == "FIRST_ASSESSMENT" && foundation.stage != null -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                // 단계 번호는 여정마다 1부터다. 직전 여정 + 1인지 journeyIndex로 본다.
                                !continuesJourney(state, item) -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                item.source in RESERVATION_SOURCES &&
                                    foundation.ladderReservations.none {
                                        it.id == item.ladderReservationId && it.measurementId == item.basisMeasurementId &&
                                            it.status !in listOf("CANCELLED", "KEPT")
                                    }
                                -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                (item.source in MEASUREMENT_SOURCES || item.basisMeasurementId != null) &&
                                    foundation.measurements.none {
                                        it.id == item.basisMeasurementId && it.valid &&
                                            (item.source !in RESERVATION_SOURCES || item.basisRunId == null || it.runId == item.basisRunId)
                                    }
                                -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                item.source in RUN_SOURCES && basisRuns[item.basisRunId]?.userId != owner.value -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                item.source == "GOAL_CHANGE" && item.goalChangeReservationId != null &&
                                    foundation.goalChanges.none {
                                        it.id == item.goalChangeReservationId && it.status != "CANCELLED" && it.field != "WEEKLY_FREQUENCY"
                                    }
                                -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                item.source == "GOAL_CHANGE" && item.profileChangeId != null && item.appliedProfileGoal == null -> {
                                    rejected(body.mutationId, item.id, "STAGE_RULE_VIOLATION")
                                }

                                else -> {
                                    val row = item.withMetadata(owner, 1, now)
                                    state.ladders[item.id] = row
                                    success(body.mutationId, item.id, row.revision, row.updatedAt)
                                }
                            }
                        if (result.status in listOf("APPLIED", "DUPLICATE")) receipt.successful[index] = result
                        result
                    }
                }
            persist()
            Response.success(BatchResultDto(results))
        }

    override suspend fun syncWeeklyGuides(body: WeeklyRunGuideBatchDto) = syncGuides(currentUserId(), body)

    private suspend fun syncGuides(
        user: Id?,
        body: WeeklyRunGuideBatchDto,
    ): Response<BatchResultDto> =
        mutex.withLock {
            if (!authenticated(user)) return@withLock failure(401, "UNAUTHORIZED")
            val owner = requireNotNull(user)
            val now = clock.now()
            if (body.items.size !in 1..53 ||
                body.items.any { it.withMetadata(now, 0, now).toDomain(owner) is DomainResult.Failure }
            ) {
                return@withLock failure(422, "VALIDATION_ERROR")
            }
            val state = account(owner)
            val receipt =
                receipt(state, "guides", body.mutationId, NetworkJson.json.encodeToJsonElement(body))
                    ?: return@withLock failure(409, "MUTATION_CONFLICT")
            val remote = foundationForAccount(owner) ?: return@withLock failure(503, "REFERENCE_UNAVAILABLE")
            val foundation = remote.getFoundation().body() ?: return@withLock failure(503, "REFERENCE_UNAVAILABLE")
            val runs = remoteRuns(remote) ?: return@withLock failure(503, "REFERENCE_UNAVAILABLE")
            if (!authenticated(owner)) return@withLock failure(401, "UNAUTHORIZED")
            val results =
                body.items.mapIndexed { index, item ->
                    receipt.successful[index]?.copy(status = "DUPLICATE") ?: run {
                        val entity = UUID.nameUUIDFromBytes("weekly-run-guide:${owner.value}:${item.weekStart}".toByteArray(Charsets.UTF_8))
                        val old = state.guides[item.weekStart]
                        val initial =
                            foundation.ladderReservations.firstOrNull {
                                it.boundary == "INITIAL_SELECTION" && it.status == "APPLIED"
                            }
                        val firstWeek = initial?.appliedWeek
                        val error =
                            when {
                                foundation.stage == null || firstWeek == null -> {
                                    "STAGE_RULE_VIOLATION"
                                }

                                item.weekStart < firstWeek -> {
                                    "STAGE_RULE_VIOLATION"
                                }

                                old == null && item.slotKinds != List(item.weeklyFrequency - 1) { "MAINTENANCE" } + "CHALLENGE" -> {
                                    "STAGE_RULE_VIOLATION"
                                }

                                item.recognizedRunIds.any { it !in runs } -> {
                                    "RUN_NOT_SYNCED"
                                }

                                item.recognizedRunIds.any {
                                    val run = runs.getValue(it)
                                    run.userId != owner.value || run.start.kind == "ASSESSMENT" ||
                                        run.start.belongingWeek != item.weekStart || run.judgement?.stageRunRecognized != true
                                } -> {
                                    "STAGE_RULE_VIOLATION"
                                }

                                else -> {
                                    null
                                }
                            }
                        val result =
                            if (error != null) {
                                rejected(body.mutationId, entity, error)
                            } else {
                                val merged =
                                    if (old == null) {
                                        item.copy(recognizedRunIds = item.recognizedRunIds.sorted())
                                    } else {
                                        old.toUpsertDto().copy(
                                            recognizedRunIds = (old.recognizedRunIds + item.recognizedRunIds).distinct().sorted(),
                                            lowerStageSuggestedAt = old.lowerStageSuggestedAt ?: item.lowerStageSuggestedAt,
                                        )
                                    }
                                val changed = old == null || old.toUpsertDto() != merged
                                val row =
                                    if (changed) {
                                        merged.withMetadata(old?.createdAt ?: now, (old?.revision ?: 0) + 1, now)
                                    } else {
                                        requireNotNull(old)
                                    }
                                state.guides[item.weekStart] = row
                                success(body.mutationId, entity, row.revision, row.updatedAt, if (changed) "APPLIED" else "DUPLICATE")
                            }
                        if (result.status in listOf("APPLIED", "DUPLICATE")) receipt.successful[index] = result
                        result
                    }
                }
            persist()
            Response.success(BatchResultDto(results))
        }

    private fun persist() {
        val state =
            StoredState(
                accounts.map { (user, account) ->
                    StoredAccount(
                        user.value,
                        account.ladders.values.toList(),
                        account.guides.values.toList(),
                        account.receipts.map { (key, receipt) ->
                            StoredReceipt(key.first, key.second, receipt.body, receipt.successful.toMap())
                        },
                    )
                },
            )
        store?.write(STORE_NAME, StoredState.serializer(), state)
    }

    private suspend fun authenticated(user: Id?): Boolean {
        if (user == null || currentUserId() != user) return false
        val profile = foundationForAccount(user)?.getProfile()?.body() ?: return false
        return profile.user.id == user.value && currentUserId() == user
    }

    private suspend fun remoteRuns(remote: FoundationApi): Map<UUID, RunDto>? {
        val runs = mutableMapOf<UUID, RunDto>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        do {
            val page = remote.listRuns(cursor, 200).body() ?: return null
            page.items.forEach { runs[it.id] = it }
            if (page.hasMore && !seen.add(page.nextCursor)) return null
            cursor = page.nextCursor
        } while (page.hasMore)
        return runs
    }

    private fun account(user: Id): Account = accounts.getOrPut(user) { Account() }

    /**
     * stage-2.0.0 여정만 받는다. id·여정 id는 근거로 다시 만들고, 첫 칸·단계 수·여정 목표는 같은 규칙으로 다시 풀어 비교한다.
     * 세계 기록 기준 같은 서버 전체 검증은 하지 않는다.
     */
    private fun matchesRules(
        item: StageLadderCreateDto,
        owner: Id,
    ): Boolean {
        val mapped = item.withMetadata(owner, 0, clock.now()).toDomain(owner)
        if (mapped !is DomainResult.Success) return false
        val value = mapped.value
        if (!value.isJourney || value.axis == Axis.RECORD) return false
        val basisId =
            when (value.source) {
                LadderSource.FIRST_ASSESSMENT, LadderSource.REASSESSMENT -> value.ladderReservationId
                LadderSource.GOAL_CHANGE -> value.goalChangeReservationId ?: value.profileChangeId
                LadderSource.NEXT_JOURNEY -> value.profileChangeId
                LadderSource.LEGACY_RESET -> value.basisMeasurementId
            } ?: return false
        if (value.id != LadderIds.create(owner, basisId) || value.journeyId != LadderIds.journeyId(value.id)) return false
        val kind = value.kind ?: return false
        val finalTarget =
            when (value.axis) {
                Axis.DURATION -> value.finalTargetDistanceMeters
                else -> value.finalTargetRecordMs
            }
        // 최종 목표 없이 연 늘리기·줄이기만 여정 목표를 칸 규칙으로 정한다. 나머지는 저장된 여정 목표로 다시 푼다.
        val target = if (kind != JourneyKind.HOLD && value.intermediateGoal != true && finalTarget == null) null else value.journeyGoal
        val plan =
            runCatching {
                LadderCalculator().create(
                    JourneyLadderInput(
                        kind,
                        value.axis,
                        value.fixedDurationMs,
                        value.targetDistanceMeters,
                        value.firstStageGoal,
                        target,
                        value.firstPaceRange,
                    ),
                )
            }.getOrNull() ?: return false
        return plan.ruleVersion == value.ruleVersion && plan.maxStageNumber == value.maxStageNumber &&
            plan.journeyGoal == value.journeyGoal && close(plan.firstGap, value.firstGap) &&
            (plan.startVdot == null) == (value.startVdot == null) && (plan.startVdot == null || close(plan.startVdot, value.startVdot))
    }

    private fun close(
        expected: Double?,
        actual: Double?,
    ): Boolean = expected != null && actual != null && kotlin.math.abs(expected - actual) <= GAP_TOLERANCE

    /** 첫 여정은 1번, 다음 여정은 서버에 있는 직전 여정 번호 + 1이다. */
    private fun continuesJourney(
        state: Account,
        item: StageLadderCreateDto,
    ): Boolean {
        val index = item.journeyIndex ?: return false
        val previous = item.previousLadderId
        if (previous == null) return index == 1 && state.ladders.values.none { it.journeyIndex != null }
        val before = state.ladders[previous]?.journeyIndex ?: return false
        return index == before + 1
    }

    private fun receipt(
        state: Account,
        scope: String,
        mutation: UUID,
        body: JsonElement,
    ): Receipt? {
        val key = scope to mutation
        val old = state.receipts[key]
        if (old != null && old.body != body) return null
        return old ?: Receipt(body).also { state.receipts[key] = it }
    }

    private fun success(
        mutation: UUID,
        entity: UUID,
        revision: Long,
        updatedAt: java.time.Instant,
        status: String = "APPLIED",
    ) = BatchItemResultDto(mutation, entity, status, revision, null, updatedAt, null)

    private fun rejected(
        mutation: UUID,
        entity: UUID,
        code: String,
        status: String = "REJECTED",
        details: JsonObject = JsonObject(emptyMap()),
    ) = BatchItemResultDto(mutation, entity, status, null, null, null, ErrorDto(ErrorBodyDto(code, code, "fake-stage", details)))

    private fun <T> failure(
        status: Int,
        code: String,
    ): Response<T> =
        Response.error(
            status,
            NetworkJson.json
                .encodeToString(ErrorDto(ErrorBodyDto(code, code, "fake-stage")))
                .toResponseBody("application/json".toMediaType()),
        )

    private companion object {
        const val STORE_NAME = FakeServerStore.STAGE
        const val GAP_TOLERANCE = 1e-9
        val RESERVATION_SOURCES = setOf("FIRST_ASSESSMENT", "REASSESSMENT")
        val MEASUREMENT_SOURCES = RESERVATION_SOURCES + "LEGACY_RESET"
        val RUN_SOURCES = setOf("GOAL_CHANGE", "NEXT_JOURNEY")
    }
}
