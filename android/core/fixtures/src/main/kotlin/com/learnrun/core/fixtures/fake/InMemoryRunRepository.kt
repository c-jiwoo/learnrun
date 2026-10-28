package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.WatchCadenceMerge
import com.learnrun.core.domain.watch.WatchSampleMerge
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * 순수 단위 테스트용 [RunRepository]. Room·outbox 없이 android-interfaces.md 1.1.0 계약의 상태 전이만 흉내 낸다.
 * 시작 snapshot 조립(프로필 체중·동의)은 005·004 몫이라 [StartRequest.startSnapshot]을 꼭 받는다.
 */
class InMemoryRunRepository(
    private val owner: UserId,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
) : RunRepository {
    private val store = MutableStateFlow<Map<RunId, RunRecord>>(emptyMap())
    private val events = MutableSharedFlow<RunCompleted>(extraBufferCapacity = 64)

    // 009 짧은 기록 전송 보류(run_upload_holds) 대신. finish(holdUpload = true)로 확정한 run id다.
    private val held = MutableStateFlow<Set<RunId>>(emptySet())

    override val completedEvents: SharedFlow<RunCompleted> = events.asSharedFlow()

    fun records(): List<RunRecord> = store.value.values.sortedByDescending { it.startedAt }

    fun heldRunIds(): Set<RunId> = held.value

    override fun observe(id: RunId): Flow<RunRecord?> = store.map { it[id] }.distinctUntilChanged()

    override fun observePage(query: RunQuery): Flow<List<RunRecord>> =
        store
            .map { runs ->
                runs.values
                    .filter { it.kind in query.kinds }
                    .filter { query.fromLocalDate == null || !it.start.localDate.isBefore(query.fromLocalDate) }
                    .filter { query.toLocalDate == null || !it.start.localDate.isAfter(query.toLocalDate) }
                    .filter {
                        query.beforeStartedAt == null || it.startedAt.isBefore(query.beforeStartedAt) ||
                            (
                                it.startedAt == query.beforeStartedAt && query.beforeId != null &&
                                    it.id.toString() < query.beforeId.toString()
                            )
                    }.sortedWith(compareByDescending<RunRecord> { it.startedAt }.thenByDescending { it.id.toString() })
                    .take(query.limit)
            }.distinctUntilChanged()

    override suspend fun start(request: StartRequest): DomainResult<RunId> {
        val id = request.runId ?: idGenerator.newId()
        if (store.value.containsKey(id)) return DomainResult.Failure(DomainError.Conflict(START_ALREADY_SAVED))
        val goalSnapshot = request.goalSnapshot ?: return validationFailure(ValidationCodes.REQUIRED, "goalSnapshot")
        val snapshot = request.startSnapshot ?: return validationFailure(ValidationCodes.REQUIRED, "startSnapshot")
        val record =
            RunRecord(
                id = id,
                userId = owner,
                kind = request.kind,
                goalSnapshot = goalSnapshot,
                mode = request.mode,
                startedAt = request.startedAt ?: clock.now(),
                start = snapshot.copy(runId = id),
                phonePosition = request.phonePosition,
                checkIn = request.checkIn?.toCheckIn(id),
                tracking = Tracking.empty().copy(weather = request.weather),
                report = null,
                judgement = Judgement.initial(),
                syncState = SyncState.PENDING,
            )
        return save(record).map { id }
    }

    override suspend fun appendTracking(
        id: RunId,
        patch: TrackingPatch,
    ): DomainResult<Unit> {
        val run = find(id) ?: return notFound()
        if (!run.inProgress) return validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
        return save(run.copy(tracking = run.tracking.merge(patch), syncState = SyncState.PENDING))
    }

    override suspend fun appendFatigueSignals(
        id: RunId,
        signals: List<FatigueSignal>,
    ): DomainResult<Unit> {
        val run = find(id) ?: return notFound()
        if (!run.inProgress) return validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
        val tracking = run.tracking.copy(fatigueSignals = upsert(run.tracking.fatigueSignals, signals) { it.id })
        return save(run.copy(tracking = tracking, syncState = SyncState.PENDING))
    }

    override suspend fun updateFatigueHeartRate(
        id: RunId,
        expectedSamples: List<HeartRateSample>,
        evaluation: FatigueEvaluation,
        driftSignals: List<FatigueSignal>?,
    ): DomainResult<Unit> {
        val run = find(id) ?: return notFound()
        val current = run.tracking.fatigueEvaluation
        if (run.inProgress || current == null) return validationFailure(ValidationCodes.NOT_ALLOWED, "fatigueEvaluation")
        if (run.tracking.heartRateSamples.orEmpty() != expectedSamples) {
            return DomainResult.Failure(DomainError.Conflict("HR_SAMPLES_CHANGED"))
        }
        return save(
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
                syncState = SyncState.PENDING,
            ),
        )
    }

    override suspend fun finish(
        id: RunId,
        result: TrackingResult,
        origin: CompletionOrigin,
        holdUpload: Boolean,
    ): DomainResult<Unit> {
        if (result.validate() is DomainResult.Failure) return validationFailure(ValidationCodes.REQUIRED, "tracking.endedAt")
        val run = find(id) ?: return notFound()
        if (!run.inProgress) return validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
        // Room 구현처럼 008이 별도로 저장한 최신 신호를 종료 snapshot과 합친다.
        val tracking =
            result.tracking.copy(
                fatigueSignals = upsert(result.tracking.fatigueSignals, run.tracking.fatigueSignals) { it.id },
            )
        val saved = save(run.copy(tracking = tracking, syncState = SyncState.PENDING))
        if (saved is DomainResult.Success && holdUpload) held.update { it + id }
        // 저장이 끝난 뒤에만 완료 이벤트를 낸다.
        if (saved is DomainResult.Success) events.emit(RunCompleted(id, origin))
        return saved
    }

    override suspend fun supplementReport(
        id: RunId,
        result: ReportResult,
    ): DomainResult<Unit> {
        val run = find(id) ?: return notFound()
        if (run.inProgress) return validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
        // gapSource는 GAP 보충 묶음이 쓰므로 report 보충이 비워 두면 기존 값을 지킨다.
        val report = result.report.copy(gapSource = result.report.gapSource ?: run.report?.gapSource)
        return save(run.copy(report = report, syncState = SyncState.PENDING))
    }

    override suspend fun supplementTracking(
        id: RunId,
        supplement: TrackingSupplement,
    ): DomainResult<Unit> {
        val run = find(id) ?: return notFound()
        if (run.inProgress) return validationFailure(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
        if (!supplement.group.appendOnly && supplement.group in run.supplementedGroups) {
            return validationFailure(ValidationCodes.SUPPLEMENT_ALREADY_APPLIED, "supplementedGroups")
        }
        if (supplement is TrackingSupplement.HeartRate &&
            !WatchSampleMerge.keepsAll(run.tracking.heartRateSamples.orEmpty(), supplement.heartRateSamples)
        ) {
            return validationFailure(ValidationCodes.NOT_ALLOWED, "heartRateSamples")
        }
        if (supplement is TrackingSupplement.HeartRate && !supplement.keepsIntervals(run.tracking.intervals)) {
            return validationFailure(ValidationCodes.NOT_ALLOWED, "intervals")
        }
        if (supplement is TrackingSupplement.Cadence &&
            !WatchCadenceMerge.keepsAll(run.tracking.cadenceSamples, supplement.cadenceSamples)
        ) {
            return validationFailure(ValidationCodes.NOT_ALLOWED, "cadenceSamples")
        }
        val updated =
            when (supplement) {
                is TrackingSupplement.Gap -> {
                    run.copy(
                        tracking = run.tracking.copy(gapSplits = supplement.gapSplits),
                        report = run.report?.copy(gapSource = supplement.gapSource),
                    )
                }

                is TrackingSupplement.Fatigue -> {
                    run.copy(
                        tracking =
                            run.tracking.copy(
                                fatigueSignals = supplement.fatigueSignals,
                                fatigueEvaluation = supplement.fatigueEvaluation,
                            ),
                    )
                }

                is TrackingSupplement.HeartRate -> {
                    run.copy(
                        tracking =
                            run.tracking.copy(
                                heartRateSamples = supplement.heartRateSamples,
                                intervals = supplement.intervals ?: run.tracking.intervals,
                            ),
                    )
                }

                is TrackingSupplement.Cadence -> {
                    run.copy(tracking = run.tracking.copy(cadenceSamples = supplement.cadenceSamples))
                }
            }
        return save(updated.copy(supplementedGroups = run.supplementedGroups + supplement.group, syncState = SyncState.PENDING))
    }

    /** 001 sync가 완료된 run을 처음 받았을 때를 흉내 낸다. 저장 뒤 SYNC_RESTORE를 낸다. */
    suspend fun restore(record: RunRecord): DomainResult<Unit> {
        val firstCompleted = find(record.id)?.inProgress != false && !record.inProgress
        val saved = save(record)
        if (saved is DomainResult.Success && firstCompleted) events.emit(RunCompleted(record.id, CompletionOrigin.SYNC_RESTORE))
        return saved
    }

    /** [InMemoryStageRepository.finalizeJudgement]가 쓴다. */
    internal fun updateJudgement(
        id: RunId,
        judgement: Judgement,
    ): DomainResult<Unit> {
        val run = find(id) ?: return notFound()
        return save(run.copy(judgement = judgement))
    }

    internal fun find(id: RunId): RunRecord? = store.value[id]

    private fun save(record: RunRecord): DomainResult<Unit> =
        record.validate().map { valid ->
            store.update { it + (valid.id to valid) }
        }

    private fun notFound(): DomainResult<Unit> = DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))

    companion object {
        const val START_ALREADY_SAVED = "START_ALREADY_SAVED"
        const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
    }
}

/** 진행 중 patch 병합. 수치는 바꾸고 목록은 seq·index 기준으로 더하거나 갱신한다. */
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
        // 목표를 처음 채운 시각은 바뀌지 않는다.
        goalCompletedAt = goalCompletedAt ?: patch.goalCompletedAt,
        cadenceValid = patch.cadenceValid ?: cadenceValid,
        trackingRuleVersion = patch.trackingRuleVersion ?: trackingRuleVersion,
        intervalSummary = patch.intervalSummary ?: intervalSummary,
    )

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
