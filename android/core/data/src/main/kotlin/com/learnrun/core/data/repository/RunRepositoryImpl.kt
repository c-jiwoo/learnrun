package com.learnrun.core.data.repository

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.run.RunAggregate
import com.learnrun.core.data.db.entity.run.RunCompletionOriginEntity
import com.learnrun.core.data.db.entity.run.RunSyncColumns
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.report.RunUploadHoldEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.consent.ConsentSnapshot
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunKey
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.WatchCadenceMerge
import com.learnrun.core.domain.watch.WatchSampleMerge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * Room run 저장소(T047~T049). 모든 쓰기는 한 Room 트랜잭션에서 run과 영역별 outbox를 같이 저장한다.
 * 진행 중 [appendTracking]은 보낼 행이 남았다는 표시만 처음 한 번 두고 payload는 다시 쓰지 않는다.
 * 그 tracking은 종료 전에 보내지 않으므로 [finish]가 전체 snapshot으로 채운다.
 * 영역(start·tracking·report·judgement)마다 local revision을 올리고 outbox 행에 그 값을 남긴다.
 */
class RunRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val outbox: OutboxWriter,
        private val clock: Clock,
        private val idGenerator: IdGenerator,
        private val notifier: RunCompletionNotifier,
        private val consents: ConsentRepository,
    ) : RunRepository {
        override val completedEvents: Flow<RunCompleted> = notifier.events

        override fun observe(id: RunId): Flow<RunRecord?> =
            databases
                .observeAccount(flowOf(null)) { db, _ ->
                    db.runDao().observeAggregate(id.toString()).map { it?.toDomain() }
                }.distinctUntilChanged()

        override fun observePage(query: RunQuery): Flow<List<RunRecord>> =
            databases
                .observeAccount(flowOf(emptyList())) { db, _ ->
                    db
                        .runDao()
                        .observePage(
                            query.kinds.toList(),
                            query.fromLocalDate,
                            query.toLocalDate,
                            query.beforeStartedAt,
                            query.limit,
                            query.beforeId?.toString(),
                        ).map { page -> page.map { it.toDomain() } }
                }.distinctUntilChanged()

        override fun observePageKeys(query: RunQuery): Flow<List<RunKey>> =
            databases
                .observeAccount(flowOf(emptyList())) { db, _ ->
                    db
                        .runDao()
                        .observePageKeys(
                            query.kinds.toList(),
                            query.fromLocalDate,
                            query.toLocalDate,
                            query.beforeStartedAt,
                            query.limit,
                            query.beforeId?.toString(),
                        ).map { page -> page.map { RunKey(it.id.toId(), it.startedAt) } }
                }.distinctUntilChanged()

        override suspend fun start(request: StartRequest): DomainResult<RunId> {
            val snapshot = request.startSnapshot ?: return validationFailure(ValidationCodes.REQUIRED, "startSnapshot")
            val goalSnapshot =
                snapshot.preparedGoalSnapshot ?: request.goalSnapshot ?: return validationFailure(ValidationCodes.REQUIRED, "goalSnapshot")
            // 이 기기에서 지금 시작하는 run은 호출한 쪽 값 대신 지금 유효한 동의를 복사한다(T124). 이후 철회·재동의로 바뀌지 않는다.
            // 이미 시작한 run(startedAt 지정: 워치 전달·표본 주입)은 시작 당시 값을 넘겨받으므로 그대로 둔다.
            val consent =
                if (request.startedAt == null) {
                    consents.snapshotAtStart()
                } else {
                    ConsentSnapshot(snapshot.aiConsentId, snapshot.trainingConsentId)
                }
            return databases.write { db, userId ->
                // watch가 넘긴 id는 그대로 쓴다(research 5절).
                val id = request.runId ?: idGenerator.newId()
                val record =
                    RunRecord(
                        id = id,
                        userId = userId,
                        kind = request.kind,
                        goalSnapshot = goalSnapshot,
                        mode = request.mode,
                        startedAt = request.startedAt ?: clock.now(),
                        start =
                            snapshot.copy(
                                runId = id,
                                aiConsentId = consent.aiConsentId,
                                trainingConsentId = consent.trainingConsentId,
                                preparedGoalSnapshot = null,
                            ),
                        phonePosition = request.phonePosition,
                        checkIn = request.checkIn?.toCheckIn(id),
                        tracking = Tracking.empty().copy(weather = request.weather),
                        report = null,
                        judgement = Judgement.initial(),
                        syncState = SyncState.PENDING,
                    )
                record.validate().flatMap { valid ->
                    db.transact {
                        // 시작 snapshot은 처음 저장한 뒤 바꾸지 않는다(data-model 6절, 서버 409).
                        if (db.runDao().getRun(id.toString()) != null) {
                            return@transact DomainResult.Failure(DomainError.Conflict(START_ALREADY_SAVED))
                        }
                        val sync = RunSyncColumns.NEW.bump(RunSection.START)
                        db.runDao().upsertAggregate(valid.toAggregate(sync))
                        outbox.run(db, valid, RunSection.START, sync.localRevision(RunSection.START))
                        DomainResult.Success(id)
                    }
                }
            }
        }

        override suspend fun appendTracking(
            id: RunId,
            patch: TrackingPatch,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    // 006은 몇 초마다 부른다. 저장 비용이 누적 점 수에 비례하지 않게 큰 시계열은 이번 seq 범위와 앞뒤 행만 읽고
                    // 든 행만 덮어쓴다(S15P31E104-296). 검증은 그 범위로 해도 저장된 행은 이미 검증된 값이라 결과가 같다.
                    val base =
                        db.runDao().getAppendBase(
                            id.toString(),
                            patch.routePoints.seqRange { it.seq },
                            patch.cadenceSamples.seqRange { it.seq },
                            patch.heartRateSamples.seqRange { it.seq },
                        ) ?: return@transact runNotFound()
                    val run = base.toDomain()
                    if (!run.inProgress) return@transact validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
                    run.copy(tracking = run.tracking.merge(patch), syncState = SyncState.PENDING).validate().map { record ->
                        val sync = base.run.sync.bump(RunSection.TRACKING)
                        db.runDao().appendTracking(record.toAggregate(sync))
                        outbox.pendingRun(db, record, RunSection.TRACKING, sync.localRevision(RunSection.TRACKING))
                    }
                }
            }

        override suspend fun appendFatigueSignals(
            id: RunId,
            signals: List<FatigueSignal>,
        ): DomainResult<Unit> =
            update(id) { run, _ ->
                if (!run.inProgress) {
                    validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
                } else {
                    val tracking = run.tracking.copy(fatigueSignals = upsert(run.tracking.fatigueSignals, signals) { it.id })
                    DomainResult.Success(Change(run.copy(tracking = tracking), setOf(RunSection.TRACKING)))
                }
            }

        override suspend fun updateFatigueHeartRate(
            id: RunId,
            expectedSamples: List<HeartRateSample>,
            evaluation: FatigueEvaluation,
            driftSignals: List<FatigueSignal>?,
        ): DomainResult<Unit> =
            update(id) { run, _ ->
                val current = run.tracking.fatigueEvaluation
                when {
                    run.inProgress || current == null -> {
                        validationFailure(ValidationCodes.NOT_ALLOWED, "fatigueEvaluation")
                    }

                    run.tracking.heartRateSamples.orEmpty() != expectedSamples -> {
                        DomainResult.Failure(DomainError.Conflict("HR_SAMPLES_CHANGED"))
                    }

                    else -> {
                        DomainResult.Success(
                            Change(
                                run.copy(
                                    tracking =
                                        run.tracking.copy(
                                            fatigueEvaluation = current.withHeartRateFrom(evaluation),
                                            fatigueSignals =
                                                driftSignals?.let { replacement ->
                                                    run.tracking.fatigueSignals.filterNot {
                                                        it.kind == FatigueSignalKind.DRIFT
                                                    } +
                                                        replacement
                                                } ?: run.tracking.fatigueSignals,
                                        ),
                                ),
                                setOf(RunSection.TRACKING),
                            ),
                        )
                    }
                }
            }

        override suspend fun finish(
            id: RunId,
            result: TrackingResult,
            origin: CompletionOrigin,
            holdUpload: Boolean,
        ): DomainResult<Unit> {
            val valid = result.validate()
            if (valid is DomainResult.Failure) return valid
            // 009 짧은 기록 hold 행은 종료 tracking·outbox와 같은 트랜잭션에 넣는다. 나누면 그 사이 sync가 tracking 행을 보낼 수 있다.
            val completion: suspend (LearnRunDatabase) -> Unit = { db ->
                if (holdUpload) {
                    db.runUploadHoldDao().insert(RunUploadHoldEntity(id.toString(), clock.now()))
                }
                db.runCompletionOriginDao().insertIfAbsent(RunCompletionOriginEntity(id.toString(), origin))
            }
            val saved =
                update(id, afterSave = completion) { run, _ ->
                    if (!run.inProgress) {
                        validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
                    } else {
                        // 008이 별도로 저장한 최신 신호는 006 종료 snapshot에 없을 수 있다.
                        // 같은 트랜잭션에서 읽은 신호를 우선해 발화·종료 상태까지 보존한다.
                        val tracking =
                            result.tracking.copy(
                                fatigueSignals = upsert(result.tracking.fatigueSignals, run.tracking.fatigueSignals) { it.id },
                            )
                        DomainResult.Success(Change(run.copy(tracking = tracking), setOf(RunSection.TRACKING)))
                    }
                }
            // 커밋이 끝난 뒤에만 낸다. 실패하면 내지 않는다(data-model 16절).
            if (saved is DomainResult.Success) notifier.publish(RunCompleted(id, origin))
            return saved
        }

        override suspend fun supplementReport(
            id: RunId,
            result: ReportResult,
        ): DomainResult<Unit> =
            update(id) { run, stored ->
                if (run.inProgress) {
                    validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
                } else {
                    // gapSource는 GAP 보충 묶음 값이라 report 보충이 비워 두면 저장된 값을 지킨다.
                    val gapSource = result.report.gapSource ?: stored.run.report.gapSource
                    DomainResult.Success(Change(run.copy(report = result.report.copy(gapSource = gapSource)), setOf(RunSection.REPORT)))
                }
            }

        override suspend fun supplementTracking(
            id: RunId,
            supplement: TrackingSupplement,
        ): DomainResult<Unit> =
            update(id) { run, _ ->
                when {
                    run.inProgress -> {
                        validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
                    }

                    !supplement.group.appendOnly && supplement.group in run.supplementedGroups -> {
                        validationFailure(ValidationCodes.SUPPLEMENT_ALREADY_APPLIED, "supplementedGroups")
                    }

                    // 심박 묶음은 여러 번 받지만 저장된 표본을 바꾸거나 지울 수 없다(서버 SUPPLEMENT_NOT_APPEND_ONLY).
                    // 워치 값이 대체하는 Health Connect 표본만 예외다(FR-020).
                    supplement is TrackingSupplement.HeartRate &&
                        !WatchSampleMerge.keepsAll(run.tracking.heartRateSamples.orEmpty(), supplement.heartRateSamples) -> {
                        validationFailure(ValidationCodes.NOT_ALLOWED, "heartRateSamples")
                    }

                    // 케이던스 묶음도 저장된 표본을 바꾸거나 지울 수 없다.
                    supplement is TrackingSupplement.Cadence &&
                        !WatchCadenceMerge.keepsAll(run.tracking.cadenceSamples, supplement.cadenceSamples) -> {
                        validationFailure(ValidationCodes.NOT_ALLOWED, "cadenceSamples")
                    }

                    // 007 심박 재계산은 구간별 inHeartRateRangeRatio만 바꿀 수 있다.
                    supplement is TrackingSupplement.HeartRate && !supplement.keepsIntervals(run.tracking.intervals) -> {
                        validationFailure(ValidationCodes.NOT_ALLOWED, "intervals")
                    }

                    else -> {
                        DomainResult.Success(supplemented(run, supplement))
                    }
                }
            }

        /** 001 sync가 완료된 run을 처음 저장한 뒤 부른다(T095·T115). */
        internal suspend fun notifyRestoredCompleted(runId: RunId) {
            notifier.publish(RunCompleted(runId, CompletionOrigin.SYNC_RESTORE))
        }

        private fun supplemented(
            run: RunRecord,
            supplement: TrackingSupplement,
        ): Change {
            val groups = run.supplementedGroups + supplement.group
            return when (supplement) {
                // gapSource는 Report에 둔다. report가 아직 없으면 열에만 남겨 두고 report 보충 때 합친다.
                is TrackingSupplement.Gap -> {
                    Change(
                        record =
                            run.copy(
                                tracking = run.tracking.copy(gapSplits = supplement.gapSplits),
                                report = run.report?.copy(gapSource = supplement.gapSource),
                                supplementedGroups = groups,
                            ),
                        sections = if (run.report != null) setOf(RunSection.TRACKING, RunSection.REPORT) else setOf(RunSection.TRACKING),
                        gapSourceWithoutReport = supplement.gapSource,
                    )
                }

                is TrackingSupplement.Fatigue -> {
                    Change(
                        record =
                            run.copy(
                                tracking =
                                    run.tracking.copy(
                                        fatigueSignals = supplement.fatigueSignals,
                                        fatigueEvaluation = supplement.fatigueEvaluation,
                                    ),
                                supplementedGroups = groups,
                            ),
                        sections = setOf(RunSection.TRACKING),
                    )
                }

                is TrackingSupplement.HeartRate -> {
                    Change(
                        record =
                            run.copy(
                                tracking =
                                    run.tracking.copy(
                                        heartRateSamples = supplement.heartRateSamples,
                                        intervals = supplement.intervals ?: run.tracking.intervals,
                                    ),
                                supplementedGroups = groups,
                            ),
                        sections = setOf(RunSection.TRACKING),
                    )
                }

                is TrackingSupplement.Cadence -> {
                    Change(
                        record =
                            run.copy(
                                tracking = run.tracking.copy(cadenceSamples = supplement.cadenceSamples),
                                supplementedGroups = groups,
                            ),
                        sections = setOf(RunSection.TRACKING),
                    )
                }
            }
        }

        /**
         * 저장된 run을 읽어 [change]로 바꾸고, 바뀐 영역의 local revision·outbox와 함께 한 트랜잭션에 저장한다.
         * [afterSave]는 저장이 성공했을 때 같은 트랜잭션 안에서 부른다.
         */
        private suspend fun update(
            id: RunId,
            afterSave: suspend (LearnRunDatabase) -> Unit = {},
            change: (RunRecord, RunAggregate) -> DomainResult<Change>,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    val stored = db.runDao().getAggregate(id.toString()) ?: return@transact runNotFound()
                    val saved = change(stored.toDomain(), stored).flatMap { saveChange(db, stored, it) }
                    if (saved is DomainResult.Success) afterSave(db)
                    saved
                }
            }

        private suspend fun saveChange(
            db: LearnRunDatabase,
            stored: RunAggregate,
            change: Change,
        ): DomainResult<Unit> =
            change.record.copy(syncState = SyncState.PENDING).validate().map { record ->
                val sync = change.sections.fold(stored.run.sync) { acc, section -> acc.bump(section) }
                var aggregate = record.toAggregate(sync)
                if (record.report == null) {
                    val gapSource = change.gapSourceWithoutReport ?: stored.run.report.gapSource
                    aggregate = aggregate.copy(run = aggregate.run.copy(report = aggregate.run.report.copy(gapSource = gapSource)))
                }
                db.runDao().upsertAggregate(aggregate)
                change.sections.forEach { outbox.run(db, record, it, sync.localRevision(it)) }
            }

        private fun runNotFound(): DomainResult.Failure = DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))

        /** 한 번에 저장할 run과 바뀐 영역. */
        private class Change(
            val record: RunRecord,
            val sections: Set<RunSection>,
            val gapSourceWithoutReport: GapSource? = null,
        )

        companion object {
            const val START_ALREADY_SAVED = "START_ALREADY_SAVED"
            const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
        }
    }

internal fun RunSyncColumns.bump(section: RunSection): RunSyncColumns =
    when (section) {
        RunSection.START -> copy(startLocalRevision = startLocalRevision + 1)
        RunSection.TRACKING -> copy(trackingLocalRevision = trackingLocalRevision + 1)
        RunSection.REPORT -> copy(reportLocalRevision = reportLocalRevision + 1)
        RunSection.JUDGEMENT -> copy(judgementLocalRevision = judgementLocalRevision + 1)
    }

internal fun RunSyncColumns.localRevision(section: RunSection): Long =
    when (section) {
        RunSection.START -> startLocalRevision
        RunSection.TRACKING -> trackingLocalRevision
        RunSection.REPORT -> reportLocalRevision
        RunSection.JUDGEMENT -> judgementLocalRevision
    }

/** 진행 중 patch 병합. 수치는 현재 값으로 바꾸고 목록은 seq·index 기준으로 더하거나 갱신한다(TrackingPatch KDoc). */
private fun Tracking.merge(patch: TrackingPatch): Tracking =
    copy(
        elapsedMs = patch.elapsedMs,
        movingMs = patch.movingMs,
        maxContinuousMovingMs = patch.maxContinuousMovingMs,
        durationGoalAchieved = patch.durationGoalAchieved,
        distanceMeters = patch.distanceMeters,
        averagePaceSecPerKm = patch.averagePaceSecPerKm,
        stepCount = patch.stepCount,
        routePoints = upsert(routePoints, patch.routePoints) { it.seq }.sortedBy { it.seq },
        splits = upsert(splits, patch.splits) { it.index }.sortedBy { it.index },
        cadenceSamples = upsert(cadenceSamples, patch.cadenceSamples) { it.seq }.sortedBy { it.seq },
        pauses = upsert(pauses, patch.pauses) { it.startedAt }.sortedBy { it.startedAt },
        weather = upsert(weather, patch.weather) { it.at }.sortedBy { it.at },
        heartRateSamples =
            if (patch.heartRateSamples.isEmpty()) {
                heartRateSamples
            } else {
                upsert(heartRateSamples.orEmpty(), patch.heartRateSamples) { it.seq }.sortedBy { it.seq }
            },
        fatigueSignals = upsert(fatigueSignals, patch.fatigueSignals) { it.id },
        voiceLogs = upsert(voiceLogs, patch.voiceLogs) { it.at to it.phraseKey },
        intervals =
            if (patch.intervals.isEmpty()) {
                intervals
            } else {
                upsert(
                    intervals.orEmpty(),
                    patch.intervals,
                ) { it.index }.sortedBy { it.index }
            },
        segments = upsert(segments, patch.segments) { it.seq }.sortedBy { it.seq },
        // 목표를 처음 채운 시각은 바뀌지 않는다(data-model 5절).
        goalCompletedAt = goalCompletedAt ?: patch.goalCompletedAt,
        cadenceValid = patch.cadenceValid ?: cadenceValid,
        trackingRuleVersion = patch.trackingRuleVersion ?: trackingRuleVersion,
        intervalSummary = patch.intervalSummary ?: intervalSummary,
    )

private fun <T> List<T>.seqRange(seq: (T) -> Int): IntRange? = if (isEmpty()) null else minOf(seq)..maxOf(seq)

private fun <T, K> upsert(
    current: List<T>,
    added: List<T>,
    key: (T) -> K,
): List<T> {
    if (added.isEmpty()) return current
    val merged = LinkedHashMap<K, T>()
    current.forEach { merged[key(it)] = it }
    added.forEach { merged[key(it)] = it }
    return merged.values.toList()
}
