package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.StageStateDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxSections
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.model.StageLadder
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** 전송 계획만 제공한다. run·foundation의 전송과 ACK는 기존 coordinator가 맡는다. */
class StageSyncHandler
    @Inject
    constructor(
        private val api: StageApi,
        private val databases: UserDatabaseProvider,
    ) {
        data class Prerequisites(
            val runIds: Set<String>,
            val preparation: OutboxEntity?,
            val ladder: OutboxEntity?,
            val promotionRunIds: Set<String>,
        )

        suspend fun beforeFoundation(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
        ): Prerequisites {
            check(opened(db, userId))
            val delta = json.decodeFromString(FoundationMutationDto.serializer(), row.payload)
            val stage = delta.stage
            val remote =
                db.syncCursorDao().get(userId.toString(), FOUNDATION_STATE)?.cursor?.let {
                    json.decodeFromString(
                        com.learnrun.core.data.network.dto.FoundationStateDto
                            .serializer(),
                        it,
                    )
                }
            // 여정(사다리)을 먼저 올린다. 이 델타의 StageState·Journey·교체 이력이 가리키는 사다리 중 아직 서버에 없는 것이다.
            val ladderIds = listOfNotNull(stage?.ladderId) + delta.journeys.map { it.ladderId } + delta.ladderHistory.map { it.newLadderId }
            val pendingLadder =
                ladderIds.distinct().firstNotNullOfOrNull { id ->
                    db.stageLadderDao().get(id.toString())?.takeIf { it.revision == 0L }
                }
            val runIds = delta.measurements.map { it.runId.toString() }.toMutableSet()
            pendingLadder?.basisRunId?.let(runIds::add)
            val preparation =
                if (pendingLadder != null) {
                    val reservation =
                        pendingLadder.ladderReservationId?.let { id ->
                            delta.ladderReservations.firstOrNull { it.id.toString() == id }
                                ?: db
                                    .stageDao()
                                    .getReservation(id)
                                    ?.toDomain()
                                    ?.toDto()
                        }
                    val measurements =
                        listOfNotNull(
                            pendingLadder.basisMeasurementId?.let {
                                db
                                    .stageDao()
                                    .getMeasurement(it)
                                    ?.toDomain()
                                    ?.toDto()
                            },
                        )
                    measurements.forEach { runIds += it.runId.toString() }
                    val prepId = stableId("stage-preparation:${row.mutationId}")
                    if (db.syncCursorDao().get(userId.toString(), acknowledged(prepId.toString())) != null) {
                        null
                    } else if (reservation != null || measurements.isNotEmpty() || delta.goalChanges.isNotEmpty()) {
                        val body =
                            delta.copy(
                                mutationId = prepId,
                                stage = null,
                                measurements = measurements,
                                ladderHistory = emptyList(),
                                ladderReservations =
                                    listOfNotNull(
                                        reservation?.copy(
                                            status = "AWAITING_SELECTION",
                                            choice = null,
                                            selectedFirstGoal = null,
                                            selectedAt = null,
                                            appliedLadderId = null,
                                            startStageNumber = null,
                                            appliedAt = null,
                                            appliedWeek = null,
                                        ),
                                    ),
                            )
                        // 실제 ACK된 예약만 선행 상태로 인정한다. 로컬 APPLIED 값은 바꾸지 않는다.
                        val remoteKnown = remote?.ladderReservations?.any { it.id == reservation?.id } == true
                        if (remoteKnown) {
                            null
                        } else {
                            persist(
                                db,
                                userId,
                                prepId,
                                OutboxKind.FOUNDATION,
                                PREPARATION,
                                json.encodeToString(FoundationMutationDto.serializer(), body),
                            )
                        }
                    } else {
                        null
                    }
                } else {
                    null
                }
            val ladderRow =
                pendingLadder?.let {
                    val id = stableId("stage-ladder:${it.id}")
                    persist(
                        db,
                        userId,
                        id,
                        OutboxKind.REGISTERED,
                        LADDER,
                        json.encodeToString(StageLadderBatchDto.serializer(), StageLadderBatchDto(id, listOf(it.toDomain().toCreateDto()))),
                        it.id,
                    )
                }
            // 상태 투영과 별개로 원래 델타의 확정 결과를 먼저 보낸다.
            val evidenceStage = sourceEvidence(db, userId, row).stage
            val promotions =
                if (evidenceStage == null) {
                    emptySet()
                } else {
                    db
                        .outboxDao()
                        .listBySection(OutboxSections.JUDGEMENT)
                        .filter { it.kind == OutboxKind.RUN }
                        .mapNotNull { db.runDao().getRun(it.entityId) }
                        .filter {
                            it.start.ladderId == evidenceStage.ladderId.toString() &&
                                it.start.challengeStageNumber == evidenceStage.currentStageNumber &&
                                it.judgement.finalizedAt == evidenceStage.reachedAt && it.judgement.promotionApplied
                        }.map { it.id }
                        .toSet()
                }
            return Prerequisites(runIds, preparation, ladderRow, promotions)
        }

        /** 성공 ACK의 wire 본문을 비교해 변경된 guide만 새 요청으로 고정한다. */
        suspend fun guides(
            db: LearnRunDatabase,
            userId: Id,
        ): List<OutboxEntity> {
            check(opened(db, userId))
            db.transact {
                check(opened(db, userId))
                val guides =
                    db.weeklyRunGuideDao().weeks(userId.toString()).mapNotNull {
                        db.weeklyRunGuideDao().get(userId.toString(), it)
                    }
                val queuedGuideIds =
                    db
                        .outboxDao()
                        .listBySection(GUIDE)
                        .mapTo(mutableSetOf()) { it.entityId }
                for (aggregate in guides) {
                    val value = aggregate.toDomain().toUpsertDto()
                    val snapshot = json.encodeToString(WeeklyRunGuideUpsertDto.serializer(), value)
                    val key = guideReceipt(value.weekStart)
                    if (db.syncCursorDao().get(userId.toString(), key)?.cursor == snapshot) continue
                    val entityId = guideId(userId, value.weekStart).toString()
                    if (!queuedGuideIds.add(entityId)) continue
                    val id = UUID.randomUUID()
                    persist(
                        db,
                        userId,
                        id,
                        OutboxKind.REGISTERED,
                        GUIDE,
                        json.encodeToString(WeeklyRunGuideBatchDto.serializer(), WeeklyRunGuideBatchDto(id, listOf(value))),
                        entityId,
                    )
                }
                DomainResult.Success(Unit)
            }
            return db.outboxDao().listBySection(GUIDE)
        }

        /** guide가 인정한 run id. 서버는 이 run들의 판정이 먼저 저장돼 있어야 guide를 받는다. 본문을 못 읽으면 IllegalArgumentException이다. */
        fun guideRunIds(row: OutboxEntity): Set<String> =
            json
                .decodeFromString(WeeklyRunGuideBatchDto.serializer(), row.payload)
                .items
                .flatMap { it.recognizedRunIds }
                .mapTo(mutableSetOf()) { it.toString() }

        data class Ack(
            val ladders: List<StageLadderDto> = emptyList(),
            val guides: List<WeeklyRunGuideDto> = emptyList(),
            val foundation: FoundationStateDto? = null,
            val supportingLadders: List<StageLadderDto> = emptyList(),
        )

        /** 모든 stage batch는 한 항목이다. outer mutationId·위치·entityId를 함께 검증한다. */
        suspend fun upload(
            row: OutboxEntity,
            foundationApi: FoundationApi,
        ): Response<Ack> {
            val result: Response<BatchResultDto> =
                when (row.section) {
                    LADDER -> api.syncLadders(json.decodeFromString(StageLadderBatchDto.serializer(), row.payload))
                    GUIDE -> api.syncWeeklyGuides(json.decodeFromString(WeeklyRunGuideBatchDto.serializer(), row.payload))
                    else -> error("Unknown stage section")
                }
            if (!result.isSuccessful) return Response.error(result.code(), requireNotNull(result.errorBody()))
            val item = result.body()?.results?.singleOrNull()
            if (item == null || item.mutationId.toString() != row.mutationId || item.entityId.toString() != row.entityId) {
                return Response.error(503, "{}".toResponseBody())
            }
            if (item.status !in setOf("APPLIED", "DUPLICATE", "CONFLICT")) {
                val code = item.error?.error?.code
                val status = if (code == "RUN_NOT_SYNCED") 503 else 422
                return Response.error(
                    status,
                    json
                        .encodeToString(
                            com.learnrun.core.data.network.dto.ErrorDto
                                .serializer(),
                            requireNotNull(item.error),
                        ).toResponseBody(),
                )
            }
            if (row.section == LADDER) {
                val page = api.listLadders()
                if (!page.isSuccessful) return Response.error(page.code(), requireNotNull(page.errorBody()))
                val canonical =
                    page.body()?.items?.singleOrNull { it.id.toString() == row.entityId }
                        ?: return Response.error(503, "{}".toResponseBody())
                val foundation =
                    if (item.status == "CONFLICT") {
                        val response = foundationApi.getFoundation()
                        if (!response.isSuccessful) return Response.error(response.code(), requireNotNull(response.errorBody()))
                        response.body() ?: return Response.error(503, "{}".toResponseBody())
                    } else {
                        null
                    }
                if (foundation?.stage != null && page.body()?.items?.none { it.id == foundation.stage.ladderId } != false) {
                    return Response.error(503, "{}".toResponseBody())
                }
                return Response.success(
                    Ack(
                        ladders = listOf(canonical),
                        foundation = foundation,
                        supportingLadders = page.body()!!.items.filter { it.id == foundation?.stage?.ladderId && it.id != canonical.id },
                    ),
                )
            }
            val body = json.decodeFromString(WeeklyRunGuideBatchDto.serializer(), row.payload)
            val week = body.items.single().weekStart
            val page = api.listWeeklyGuides(week, week)
            if (!page.isSuccessful) return Response.error(page.code(), requireNotNull(page.errorBody()))
            val canonical =
                page.body()?.items?.singleOrNull { it.weekStart == week }
                    ?: return Response.error(503, "{}".toResponseBody())
            return Response.success(Ack(guides = listOf(canonical)))
        }

        suspend fun ack(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
            ack: Ack,
        ) {
            check(opened(db, userId))
            ack.supportingLadders.filter { remote -> ack.ladders.none { it.id == remote.id } }.forEach {
                db.stageLadderDao().restore(requireNotNull(it.toDomain(userId).getOrNull()).toEntity())
            }
            for (wire in ack.ladders) {
                val canonical = requireNotNull(wire.toDomain(userId).getOrNull())
                val local = requireNotNull(db.stageLadderDao().get(wire.id.toString()))
                val serverState = ack.foundation?.stage
                if (serverState != null && serverState.ladderId != wire.id) {
                    reconcileSuccessor(db, userId, wire, requireNotNull(ack.foundation))
                    db.stageLadderDao().restore(canonical.toEntity())
                    continue
                }
                // 판정·시작 조건을 만들어 내지 않는다. 기존 calculator가 제공하는 상태 투영만 바꾼다.
                if (local.toDomain().toCreateDto() != wire.toCreateDto()) {
                    val differentSelection =
                        local.toDomain().let {
                            it.firstStageGoal != canonical.firstStageGoal || it.firstPaceRange != canonical.firstPaceRange ||
                                it.firstStageNumber != canonical.firstStageNumber || it.axis != canonical.axis
                        }
                    val reservation = ack.foundation?.ladderReservations?.firstOrNull { it.id == wire.ladderReservationId }
                    val basisRun =
                        wire.basisRunId?.toString()
                            ?: wire.basisMeasurementId?.let { db.stageDao().getMeasurement(it.toString())?.runId }
                    val appliedWeek =
                        reservation?.appliedWeek
                            ?: com.learnrun.core.domain.stage.WeekCalendar.weekOf(
                                wire.appliedAt,
                                requireNotNull(
                                    basisRun?.let {
                                        db
                                            .runDao()
                                            .getRun(it)
                                            ?.start
                                            ?.zoneId
                                    },
                                ),
                            )
                    val calculator =
                        com.learnrun.core.domain.stage
                            .LadderCalculator()
                    for (pending in db.outboxDao().listByKinds(listOf(OutboxKind.FOUNDATION))) {
                        val delta = json.decodeFromString(FoundationMutationDto.serializer(), pending.payload)
                        val state = delta.stage?.takeIf { it.ladderId == wire.id }
                        if (state == null) {
                            alignQueuedJourneys(db, userId, pending, delta, canonical)
                            continue
                        }
                        val canonicalNumber =
                            if (differentSelection) {
                                ack.foundation
                                    ?.stage
                                    ?.takeIf { it.ladderId == wire.id }
                                    ?.currentStageNumber ?: wire.firstStageNumber
                            } else {
                                state.currentStageNumber
                            }
                        val step = calculator.stepAt(canonical, canonicalNumber)
                        val frozen = db.syncCursorDao().get(userId.toString(), receipt(pending.mutationId)) != null
                        if (frozen || step == null) {
                            // 원본은 보존하고 일반 충돌 표시로 올린다. 이미 보낸 본문·고른 선택은 재작성하지 않는다.
                            db.outboxDao().update(
                                pending.copy(
                                    state = SyncState.CONFLICT,
                                    nextAttemptAt = null,
                                    lastError = "CONFLICT:STAGE_CANONICAL_SELECTION",
                                ),
                            )
                            continue
                        }
                        val projected =
                            state.copy(
                                currentStageNumber = canonicalNumber,
                                axis = wire.axis,
                                firstStageNumber = wire.firstStageNumber,
                                firstStageGoal = wire.firstStageGoal,
                                maintenanceGoal = step.maintenanceGoal.toDto(),
                                challengeGoal = step.challengeGoal?.toDto(),
                                targetPace = step.paceRange.toDto(),
                                reachedAt =
                                    if (differentSelection) {
                                        ack.foundation
                                            ?.stage
                                            ?.takeIf { it.ladderId == wire.id }
                                            ?.reachedAt ?: wire.appliedAt
                                    } else if (state.currentStageNumber == wire.firstStageNumber) {
                                        wire.appliedAt
                                    } else {
                                        state.reachedAt
                                    },
                                journeyId = wire.journeyId ?: state.journeyId,
                                journeyKind = wire.kind ?: state.journeyKind,
                            )
                        val history =
                            delta.ladderHistory.map {
                                if (it.newLadderId == wire.id) {
                                    it.copy(
                                        newGoal = wire.firstStageGoal,
                                        appliedAt = wire.appliedAt,
                                        appliedWeek = appliedWeek,
                                        selectedAt = minOf(it.selectedAt, wire.appliedAt),
                                        newJourneyId = wire.journeyId ?: it.newJourneyId,
                                        newJourneyKind = wire.kind ?: it.newJourneyKind,
                                    )
                                } else {
                                    it
                                }
                            }
                        val reservations =
                            delta.ladderReservations.map { reservation ->
                                if (reservation.appliedLadderId != wire.id || reservation.status != "APPLIED") {
                                    reservation
                                } else {
                                    ack.foundation?.ladderReservations?.firstOrNull {
                                        it.id == reservation.id && it.status == "APPLIED"
                                    } ?: reservation.copy(
                                        choice = if (reservation.recommendedFirstGoal == wire.firstStageGoal) "DEFAULT" else "EASIER",
                                        selectedFirstGoal = wire.firstStageGoal,
                                        selectedAt = minOf(requireNotNull(reservation.selectedAt), wire.appliedAt),
                                        appliedAt = wire.appliedAt,
                                        appliedWeek = appliedWeek,
                                        startStageNumber = wire.firstStageNumber,
                                        appliedJourneyId = wire.journeyId ?: reservation.appliedJourneyId,
                                        journeyKind = wire.kind ?: reservation.journeyKind,
                                    )
                                }
                            }
                        // 같은 델타로 올라가는 001 Journey도 서버 여정 값(단계 수·여정 목표 등)으로 맞춘다.
                        val journeys = delta.journeys.map { if (it.ladderId == wire.id) it.alignedTo(canonical) else it }
                        db.outboxDao().update(
                            pending.copy(
                                payload =
                                    json.encodeToString(
                                        FoundationMutationDto.serializer(),
                                        delta.copy(
                                            stage = projected,
                                            ladderHistory = history,
                                            ladderReservations = reservations,
                                            journeys = journeys,
                                        ),
                                    ),
                            ),
                        )
                        db.syncCursorDao().upsert(
                            SyncCursorEntity(userId.toString(), "stage-canonical-source:${pending.mutationId}", pending.payload, null),
                        )
                        val snapshot =
                            FoundationStateDto(
                                revision = 0,
                                updatedAt = wire.updatedAt,
                                stage = null,
                                ladderReservations = reservations,
                            ).toDomain(userId)
                                .getOrNull()
                        if (snapshot != null) db.stageDao().upsertReservations(snapshot.ladderReservations.map { it.toEntity() })
                    }
                    val state = db.stageDao().getStage(userId.toString())?.toDomain()
                    if (state?.ladderId == canonical.id) {
                        val canonicalState = ack.foundation?.stage?.takeIf { it.ladderId == wire.id }
                        val step =
                            calculator.stepAt(
                                canonical,
                                if (differentSelection) {
                                    canonicalState?.currentStageNumber
                                        ?: wire.firstStageNumber
                                } else {
                                    state.currentStageNumber
                                },
                            )
                        if (step != null) {
                            db.stageDao().upsertStage(
                                state
                                    .copy(
                                        currentStageNumber = step.stageNumber,
                                        axis = canonical.axis,
                                        firstStageNumber = canonical.firstStageNumber,
                                        firstStageGoal = canonical.firstStageGoal,
                                        maintenanceGoal = step.maintenanceGoal,
                                        challengeGoal = step.challengeGoal,
                                        targetPace = step.paceRange,
                                        reachedAt =
                                            if (differentSelection) {
                                                canonicalState?.reachedAt ?: wire.appliedAt
                                            } else if (state.currentStageNumber ==
                                                canonical.firstStageNumber
                                            ) {
                                                wire.appliedAt
                                            } else {
                                                state.reachedAt
                                            },
                                        journeyId = canonical.journeyId ?: state.journeyId,
                                        journeyKind = canonical.kind ?: state.journeyKind,
                                    ).toEntity(),
                            )
                        }
                    }
                    alignLocalJourney(db, canonical)
                }
                db.stageLadderDao().restore(canonical.toEntity())
            }
            ack.foundation?.let { foundation ->
                reconcileUnsentReplacements(db, userId, foundation)
                val cursor = db.syncCursorDao().get(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION)
                db.syncCursorDao().upsert(
                    SyncCursorEntity(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION, cursor?.cursor, foundation.revision),
                )
                db.syncCursorDao().upsert(
                    SyncCursorEntity(
                        userId.toString(),
                        FOUNDATION_STATE,
                        json.encodeToString(FoundationStateDto.serializer(), foundation),
                        foundation.revision,
                    ),
                )
            }
            for (wire in ack.guides) {
                db.weeklyRunGuideDao().restore(requireNotNull(wire.toDomain(userId).getOrNull()).toEntity())
                db.syncCursorDao().upsert(
                    SyncCursorEntity(
                        userId.toString(),
                        guideReceipt(wire.weekStart),
                        json.encodeToString(
                            WeeklyRunGuideUpsertDto.serializer(),
                            wire.toUpsertDto().copy(recognizedRunIds = wire.recognizedRunIds.sorted()),
                        ),
                        wire.revision,
                    ),
                )
            }
            db.outboxDao().delete(row.mutationId)
            db.syncCursorDao().delete(row.userId, receipt(row.mutationId))
        }

        /** 서버 사다리로 바뀐 여정의 로컬 001 Journey를 맞춘다. 시작 근거·시각·종료는 로컬 값을 지킨다. */
        private suspend fun alignLocalJourney(
            db: LearnRunDatabase,
            canonical: StageLadder,
        ) {
            val id = canonical.journeyId ?: return
            val local = db.journeyDao().getJourney(id.toString())?.toDomain() ?: return
            if (local.ladderId != canonical.id) return
            val aligned = local.alignedTo(canonical)
            if (aligned != local) db.journeyDao().upsertJourneys(listOf(aligned.toEntity()))
        }

        /** StageState 없이 Journey만 담은 미전송 델타. 이미 보낸 본문은 고치지 않고 서버 판단에 맡긴다. */
        private suspend fun alignQueuedJourneys(
            db: LearnRunDatabase,
            userId: Id,
            pending: OutboxEntity,
            delta: FoundationMutationDto,
            canonical: StageLadder,
        ) {
            if (delta.journeys.none { it.ladderId == canonical.id.value }) return
            if (db.syncCursorDao().get(userId.toString(), receipt(pending.mutationId)) != null) return
            val journeys = delta.journeys.map { if (it.ladderId == canonical.id.value) it.alignedTo(canonical) else it }
            if (journeys == delta.journeys) return
            db.outboxDao().update(
                pending.copy(payload = json.encodeToString(FoundationMutationDto.serializer(), delta.copy(journeys = journeys))),
            )
        }

        private suspend fun reconcileSuccessor(
            db: LearnRunDatabase,
            userId: Id,
            obsolete: StageLadderDto,
            foundation: FoundationStateDto,
        ) {
            val server = requireNotNull(foundation.stage)
            for (pending in db.outboxDao().listByKinds(listOf(OutboxKind.FOUNDATION))) {
                val delta = json.decodeFromString(FoundationMutationDto.serializer(), pending.payload)
                if (delta.stage?.ladderId != obsolete.id) continue
                // 원래 선택과 진행 근거는 보존하고, 보내지 않은 상태 투영만 서버의 현재 사다리로 맞춘다.
                db.syncCursorDao().upsert(
                    SyncCursorEntity(userId.toString(), "stage-canonical-source:${pending.mutationId}", pending.payload, null),
                )
                if (db.syncCursorDao().get(userId.toString(), receipt(pending.mutationId)) != null) {
                    db.outboxDao().update(
                        pending.copy(state = SyncState.CONFLICT, nextAttemptAt = null, lastError = "CONFLICT:STAGE_CANONICAL_SELECTION"),
                    )
                    continue
                }
                val projected =
                    delta.copy(
                        stage = server,
                        ladderReservations =
                            delta.ladderReservations.map { local ->
                                foundation.ladderReservations.firstOrNull { it.id == local.id } ?: local
                            },
                        ladderHistory =
                            delta.ladderHistory.map { local ->
                                foundation.ladderHistory.firstOrNull { it.id == local.id } ?: local
                            },
                    )
                db.outboxDao().update(pending.copy(payload = json.encodeToString(FoundationMutationDto.serializer(), projected)))
            }
            val decoded = requireNotNull(foundation.toDomain(userId).getOrNull())
            val local = db.stageDao().getStage(userId.toString())
            if (local?.ladderId == obsolete.id.toString()) {
                db.stageDao().upsertStage(requireNotNull(decoded.stage).toEntity())
            }
            db.stageDao().upsertReservations(
                decoded.ladderReservations.filter { it.appliedLadderId?.value == obsolete.id }.map { it.toEntity() },
            )
            db.stageDao().insertHistory(decoded.ladderHistory.map { it.toEntity() })
        }

        /** 미전송 교체 메타데이터를 맞추되 기존 run의 시작 조건과 확정 결과는 보존한다. */
        private suspend fun reconcileUnsentReplacements(
            db: LearnRunDatabase,
            userId: Id,
            foundation: FoundationStateDto,
        ) {
            var previous = foundation.stage ?: return
            // 기반 상태 행과 사다리 영역 행만 쓴다. 본문이 큰 run 행은 읽지 않는다.
            val rows =
                (
                    db.outboxDao().listByKinds(
                        listOf(OutboxKind.FOUNDATION),
                    ) + db.outboxDao().listBySection(LADDER)
                ).distinctBy { it.mutationId }
            val calculator = LadderCalculator()
            val correctedStates = mutableMapOf<UUID, StageStateDto>()
            for (pending in rows.filter { it.kind == OutboxKind.FOUNDATION }) {
                val delta = json.decodeFromString(FoundationMutationDto.serializer(), pending.payload)
                val state = delta.stage ?: continue
                val canonical = correctedStates[state.ladderId]
                if (canonical != null) {
                    if (pending.state == SyncState.PENDING && pending.attempts == 0 &&
                        db.syncCursorDao().get(userId.toString(), receipt(pending.mutationId)) == null
                    ) {
                        val projected =
                            canonical.copy(weeklyCompletedRuns = state.weeklyCompletedRuns, belongingWeek = state.belongingWeek)
                        db.syncCursorDao().upsert(
                            SyncCursorEntity(userId.toString(), "stage-canonical-source:${pending.mutationId}", pending.payload, null),
                        )
                        db.outboxDao().update(
                            pending.copy(payload = json.encodeToString(FoundationMutationDto.serializer(), delta.copy(stage = projected))),
                        )
                        val snapshot = FoundationStateDto(0, foundation.updatedAt, projected).toDomain(userId).getOrNull()!!
                        if (db.stageDao().getStage(userId.toString())?.ladderId == state.ladderId.toString()) {
                            db.stageDao().upsertStage(requireNotNull(snapshot.stage).toEntity())
                        }
                        previous = projected
                    }
                    continue
                }
                if (state.ladderId == previous.ladderId) continue
                val history =
                    delta.ladderHistory.singleOrNull {
                        it.newLadderId == state.ladderId && it.previousLadderId == previous.ladderId
                    } ?: continue
                val local = db.stageLadderDao().get(state.ladderId.toString()) ?: continue
                val metadata = rows.filter { it.section == LADDER && it.entityId == local.id }
                if (local.revision != 0L || local.source.name !in setOf("REASSESSMENT", "GOAL_CHANGE") ||
                    pending.state != SyncState.PENDING || pending.attempts != 0 ||
                    db.syncCursorDao().get(userId.toString(), receipt(pending.mutationId)) != null ||
                    metadata.any {
                        it.state != SyncState.PENDING || it.attempts != 0 ||
                            db.syncCursorDao().get(userId.toString(), receipt(it.mutationId)) != null
                    }
                ) {
                    continue
                }
                val number = previous.currentStageNumber + 1
                if (local.firstStageNumber == number) {
                    previous = state
                    continue
                }
                val corrected =
                    local.toDomain().copy(
                        firstStageNumber = number,
                        maxStageNumber = number + local.maxStageNumber - local.firstStageNumber,
                    )
                val step = requireNotNull(calculator.stepAt(corrected, number))
                val projected =
                    state.copy(
                        firstStageNumber = number,
                        currentStageNumber = number,
                        maintenanceGoal = step.maintenanceGoal.toDto(),
                        challengeGoal = step.challengeGoal?.toDto(),
                        targetPace = step.paceRange.toDto(),
                    )
                val reservations =
                    delta.ladderReservations.map {
                        if (it.appliedLadderId == state.ladderId) it.copy(startStageNumber = number) else it
                    }
                val histories =
                    delta.ladderHistory.map {
                        if (it.id == history.id) {
                            it.copy(previousLastStageNumber = previous.currentStageNumber, newStartStageNumber = number)
                        } else {
                            it
                        }
                    }
                db.syncCursorDao().upsert(
                    SyncCursorEntity(userId.toString(), "stage-canonical-source:${pending.mutationId}", pending.payload, null),
                )
                db.syncCursorDao().upsert(
                    SyncCursorEntity(
                        userId.toString(),
                        "stage-canonical-ladder:${local.id}",
                        json.encodeToString(StageLadderCreateDto.serializer(), local.toDomain().toCreateDto()),
                        null,
                    ),
                )
                db.stageLadderDao().restore(corrected.toEntity())
                for (row in metadata) {
                    val body = StageLadderBatchDto(UUID.fromString(row.mutationId), listOf(corrected.toCreateDto()))
                    db.outboxDao().update(row.copy(payload = json.encodeToString(StageLadderBatchDto.serializer(), body)))
                }
                db.outboxDao().update(
                    pending.copy(
                        payload =
                            json.encodeToString(
                                FoundationMutationDto.serializer(),
                                delta.copy(stage = projected, ladderReservations = reservations, ladderHistory = histories),
                            ),
                    ),
                )
                val snapshot =
                    FoundationStateDto(0, foundation.updatedAt, projected, ladderReservations = reservations)
                        .toDomain(userId)
                        .getOrNull()!!
                db.stageDao().upsertReservations(snapshot.ladderReservations.map { it.toEntity() })
                if (db.stageDao().getStage(userId.toString())?.ladderId == local.id) {
                    db.stageDao().upsertStage(requireNotNull(snapshot.stage).toEntity())
                }
                previous = projected
                correctedStates[state.ladderId] = projected
            }
        }

        /** 교체된 사다리에서 늦게 도착한 승급이 오를 수 있는 가장 높은 단계. */
        private fun latePromotionLimit(
            previousLastStageNumber: Int,
            ladderMaxStageNumber: Int?,
        ): Int = maxOf(previousLastStageNumber + 1, ladderMaxStageNumber ?: 0)

        /** 409로 거절된 순수 승급 델타를 새 요청으로 수렴한다. 원본은 새 요청 ACK까지 남긴다. */
        suspend fun reconcileLatePromotion(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
            foundation: FoundationStateDto,
        ): Boolean {
            if (!opened(db, userId)) return false
            val delta = json.decodeFromString(FoundationMutationDto.serializer(), row.payload)
            val local = delta.stage ?: return false
            val evidence = sourceEvidence(db, userId, row).stage ?: return false
            val server = foundation.stage ?: return false
            if (delta.goalChanges.isNotEmpty() || delta.measurements.isNotEmpty() || delta.ladderHistory.isNotEmpty() ||
                delta.ladderReservations.isNotEmpty() || local.currentStageNumber > server.currentStageNumber
            ) {
                return false
            }
            // 이전 사다리의 늦은 통과는 교체 당시 현재보다 높은 아무 대상일 수 있다(FR-031, 2026-11-05).
            // 로컬에 이전 사다리가 남아 있으면 그 최고 단계까지, 없으면 예전처럼 교체 당시 현재 + 1까지만 받는다.
            val localMax = db.stageLadderDao().get(local.ladderId.toString())?.maxStageNumber
            val evidenceMax = db.stageLadderDao().get(evidence.ladderId.toString())?.maxStageNumber
            if (local.ladderId != server.ladderId &&
                foundation.ladderHistory.none {
                    it.previousLadderId == local.ladderId &&
                        local.currentStageNumber <= latePromotionLimit(it.previousLastStageNumber, localMax)
                }
            ) {
                return false
            }
            val proof =
                db
                    .runDao()
                    .promotionEvidence(userId.toString(), evidence.ladderId.toString(), evidence.currentStageNumber, evidence.reachedAt)
                    .any {
                        it.start.ladderId == evidence.ladderId.toString() && it.start.challengeStageNumber == evidence.currentStageNumber &&
                            it.judgement.promotionApplied && it.judgement.finalizedAt == evidence.reachedAt &&
                            it.judgement.status.name == "PASSED" && it.tracking.completed == true && it.report.passed == true &&
                            it.sync.judgementRevision != null &&
                            (
                                evidence.ladderId == server.ladderId ||
                                    foundation.ladderHistory.any { history ->
                                        history.previousLadderId == evidence.ladderId &&
                                            evidence.currentStageNumber <=
                                            latePromotionLimit(
                                                history.previousLastStageNumber,
                                                evidenceMax,
                                            ) &&
                                            !it.startedAt.isAfter(history.appliedAt)
                                    }
                            ) &&
                            rowsForJudgementAbsent(db, it.id)
                    }
            if (!proof) return false
            val canonicalLadder =
                if (local.ladderId != server.ladderId) {
                    val page = api.listLadders()
                    check(page.isSuccessful)
                    val wire = requireNotNull(page.body()?.items?.singleOrNull { it.id == server.ladderId })
                    requireNotNull(wire.toDomain(userId).getOrNull())
                } else {
                    null
                }
            return db
                .transact {
                    check(opened(db, userId))
                    canonicalLadder?.let { db.stageLadderDao().restore(it.toEntity()) }
                    val id = UUID.fromString(canonicalRetryId(row.mutationId))
                    val body = delta.copy(mutationId = id, baseRevision = foundation.revision, stage = server)
                    persist(
                        db,
                        userId,
                        id,
                        OutboxKind.FOUNDATION,
                        OutboxSections.FOUNDATION_SYNC,
                        json.encodeToString(FoundationMutationDto.serializer(), body),
                    )
                    db.syncCursorDao().upsert(SyncCursorEntity(userId.toString(), "stage-canonical-parent:$id", row.mutationId, null))
                    db.outboxDao().update(row.copy(section = CANONICAL_SOURCE, state = SyncState.CONFLICT, nextAttemptAt = null))
                    db.syncCursorDao().upsert(
                        SyncCursorEntity(userId.toString(), SyncCursorEntity.STREAM_FOUNDATION, null, foundation.revision),
                    )
                    DomainResult.Success(true)
                }.getOrNull() == true
        }

        private suspend fun rowsForJudgementAbsent(
            db: LearnRunDatabase,
            id: String,
        ): Boolean = db.outboxDao().listByEntity(id).none { it.section == OutboxSections.JUDGEMENT }

        /** 재시도 요청의 서버 상태가 아니라 최초 델타의 불변 승급 근거를 읽는다. */
        private suspend fun sourceEvidence(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
        ): FoundationMutationDto {
            check(row.userId == userId.toString())
            var source = row
            while (true) {
                val parent = db.syncCursorDao().get(userId.toString(), "stage-canonical-parent:${source.mutationId}")?.cursor ?: break
                source = requireNotNull(db.outboxDao().get(parent))
                check(source.userId == userId.toString())
            }
            val payload =
                db.syncCursorDao().get(userId.toString(), "stage-canonical-source:${source.mutationId}")?.cursor ?: source.payload
            return json.decodeFromString(FoundationMutationDto.serializer(), payload)
        }

        private suspend fun persist(
            db: LearnRunDatabase,
            userId: Id,
            id: UUID,
            kind: OutboxKind,
            section: String,
            payload: String,
            entityId: String = id.toString(),
        ): OutboxEntity {
            if (section == LADDER) {
                db
                    .outboxDao()
                    .listByEntity(entityId)
                    .firstOrNull { it.section == LADDER }
                    ?.let { return it }
            }
            db.outboxDao().get(id.toString())?.let { return it }
            val row =
                OutboxEntity(
                    id.toString(),
                    userId.toString(),
                    entityId,
                    kind,
                    section,
                    0,
                    0,
                    payload,
                    SyncState.PENDING,
                    0,
                    null,
                    null,
                )
            db.outboxDao().insert(row)
            return row
        }

        private fun opened(
            db: LearnRunDatabase,
            userId: Id,
        ) = databases.current.value?.let { it.database === db && it.userId == userId } == true

        companion object {
            const val LADDER = "stage-ladder"
            const val GUIDE = "stage-guide"
            const val PREPARATION = "stage-preparation"
            const val FOUNDATION_STATE = "stage-foundation"
            const val CANONICAL_SOURCE = "stage-canonical-source"

            fun receipt(id: String) = "stage-request:$id"

            fun acknowledged(id: String) = "stage-acked:$id"

            fun canonicalRetryId(sourceId: String) = stableId("stage-canonical-retry:$sourceId").toString()

            private val json get() = NetworkJson.json

            private fun guideReceipt(week: LocalDate) = "stage-guide:$week"

            private fun stableId(name: String): UUID = UUID.nameUUIDFromBytes(name.toByteArray(Charsets.UTF_8))

            private fun guideId(
                userId: Id,
                week: LocalDate,
            ) = stableId("weekly-run-guide:$userId:$week")
        }
    }
