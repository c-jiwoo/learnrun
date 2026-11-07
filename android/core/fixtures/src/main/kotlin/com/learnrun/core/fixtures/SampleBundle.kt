package com.learnrun.core.fixtures

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.run.CheckInInput
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.ReportResult
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import java.time.Instant
import java.time.ZoneId

/** DUPLICATE_MUTATION용 재전송 묶음. [sameBody]면 원래 ack를, 아니면 409를 기대한다. */
data class MutationReplay(
    val mutationId: Id,
    val run: RunRecord,
    val sameBody: Boolean,
)

/**
 * 시나리오 하나의 표본(android-interfaces.md 샘플 기록 생성기).
 * profile·stage·측정·예약·run·동의 이력을 담고 [seedInto]로 repository에 넣는다.
 */
data class SampleBundle(
    val scenario: SampleScenario,
    val seed: Long,
    val owner: UserId,
    val generatedAt: Instant,
    val deviceZone: ZoneId,
    val profile: UserProfile,
    val stageState: StageState?,
    val measurements: List<MeasurementResult>,
    val ladderReservations: List<LadderReservation>,
    val ladderReplacements: List<LadderReplacementHistory>,
    val goalChangeReservations: List<GoalChangeReservation>,
    val runs: List<RunRecord>,
    val consents: List<ConsentRecord>,
    // 이 시나리오에서 서버가 현재 발효 중이라고 보는 동의 문구 버전.
    val consentVersions: Map<ConsentKind, String>,
    val mutationReplays: List<MutationReplay> = emptyList(),
    val stageLadders: List<StageLadder> = emptyList(),
    val weeklyRunGuides: List<WeeklyRunGuide> = emptyList(),
    // 012 연속 기록 샘플: run이 이 기기에 처음 들어온 시각. 비어 있으면 주입 뒤 처음 판정할 때의 시각이 남는다.
    val runArrivals: Map<RunId, Instant> = emptyMap(),
    // 1.6.0 여정. 1.6.0 전 기록만 담은 시나리오는 비어 있다.
    val journeys: List<Journey> = emptyList(),
) {
    /** owner를 뺀, generator가 새로 만든 id 전부. 같은 id가 두 번 나오면 그대로 두 번 들어 있다. */
    fun generatedIds(): List<Id> =
        buildList {
            addAll(measurements.map { it.id })
            addAll(ladderReservations.map { it.id })
            // 실제 사다리가 있으면 예약의 참조 id를 생성 id로 중복 집계하지 않는다.
            val representedLadderIds = stageLadders.map { it.id }.toSet()
            addAll(ladderReservations.mapNotNull { it.appliedLadderId }.filter { it !in representedLadderIds })
            addAll(stageLadders.map { it.id })
            addAll(journeys.map { it.id })
            // 여정 전환으로 생긴 사다리. 예약·실제 사다리로 이미 센 id는 빼고 센다.
            val countedLadderIds = representedLadderIds + ladderReservations.mapNotNull { it.appliedLadderId }
            addAll(ladderReplacements.filter { it.newJourneyId != null }.map { it.newLadderId }.filter { it !in countedLadderIds })
            addAll(ladderReplacements.map { it.id })
            addAll(goalChangeReservations.map { it.id })
            addAll(runs.map { it.id })
            addAll(runs.flatMap { run -> run.tracking.fatigueSignals.map { it.id } })
            addAll(consents.map { it.id })
            addAll(mutationReplays.map { it.mutationId }.distinct())
        }

    /** 각 모델의 validate()와 bundle 안 참조(owner·동의·측정·사다리·신호)를 확인한다. 첫 오류만 돌려준다. */
    fun validate(): DomainResult<SampleBundle> {
        val currentYear = RunCalendar.localDateOf(generatedAt, deviceZone).year
        val modelResults =
            sequence {
                yield("profile" to profile.validate(currentYear))
                stageState?.let { yield("stageState" to it.validate()) }
                journeys.forEachIndexed { i, it -> yield("journeys[$i]" to it.validate()) }
                stageLadders.forEachIndexed { i, it -> yield("stageLadders[$i]" to it.validate()) }
                weeklyRunGuides.forEachIndexed { i, it -> yield("weeklyRunGuides[$i]" to it.validate()) }
                measurements.forEachIndexed { i, it -> yield("measurements[$i]" to it.validate()) }
                ladderReservations.forEachIndexed { i, it -> yield("ladderReservations[$i]" to it.validate()) }
                ladderReplacements.forEachIndexed { i, it -> yield("ladderReplacements[$i]" to it.validate()) }
                goalChangeReservations.forEachIndexed { i, it -> yield("goalChangeReservations[$i]" to it.validate()) }
                runs.forEachIndexed { i, it -> yield("runs[$i]" to it.validate()) }
                consents.forEachIndexed { i, it -> yield("consents[$i]" to it.validate()) }
                mutationReplays.forEachIndexed { i, it -> yield("mutationReplays[$i].run" to it.run.validate()) }
            }
        modelResults.firstNotNullOfOrNull { (path, result) -> result.errorOrNull()?.let { path to it } }?.let { (path, error) ->
            return if (error is DomainError.Validation) {
                validationFailure(error.code, listOfNotNull(path, error.field).joinToString("."))
            } else {
                DomainResult.Failure(error)
            }
        }
        return referenceError()?.let { (code, field) -> validationFailure(code, field) } ?: DomainResult.Success(this)
    }

    private fun referenceError(): Pair<String, String>? {
        val ids = generatedIds()
        if (ids.size != ids.toSet().size) return ValidationCodes.DUPLICATE to "generatedIds"
        if (profile.userId != owner) return ValidationCodes.MISMATCH to "profile.userId"

        val ownedUserIds =
            listOfNotNull(stageState?.userId) +
                measurements.map { it.userId } +
                ladderReservations.map { it.userId } +
                ladderReplacements.map { it.userId } +
                goalChangeReservations.map { it.userId } +
                runs.map { it.userId } +
                consents.map { it.userId } +
                stageLadders.map { it.userId } +
                weeklyRunGuides.map { it.userId } +
                journeys.map { it.userId }
        if (ownedUserIds.any { it != owner }) return ValidationCodes.MISMATCH to "userId"
        journeyReferenceError()?.let { return it }

        val consentKinds = consents.associate { it.id to it.kind }
        runs.forEachIndexed { i, run ->
            run.start.aiConsentId?.let {
                if (consentKinds[it] != ConsentKind.AI_FEEDBACK) return ValidationCodes.MISMATCH to "runs[$i].start.aiConsentId"
            }
            run.start.trainingConsentId?.let {
                if (consentKinds[it] != ConsentKind.TRAINING) return ValidationCodes.MISMATCH to "runs[$i].start.trainingConsentId"
            }
            val signalIds =
                run.tracking.fatigueSignals
                    .map { it.id }
                    .toSet()
            run.tracking.voiceLogs.forEach { log ->
                if (log.triggerSignalId != null && log.triggerSignalId !in signalIds) {
                    return ValidationCodes.MISMATCH to "runs[$i].tracking.voiceLogs.triggerSignalId"
                }
            }
        }

        val assessmentRunIds = runs.filter { it.kind == RunKind.ASSESSMENT }.map { it.id }.toSet()
        measurements.forEachIndexed { i, measurement ->
            if (measurement.runId !in assessmentRunIds) return ValidationCodes.MISMATCH to "measurements[$i].runId"
        }
        val measurementIds = measurements.map { it.id }.toSet()
        ladderReservations.forEachIndexed { i, reservation ->
            if (reservation.measurementId !in measurementIds) return ValidationCodes.MISMATCH to "ladderReservations[$i].measurementId"
        }
        stageLadders.forEachIndexed { i, ladder ->
            ladder.ladderReservationId?.let { id ->
                val reservation = ladderReservations.singleOrNull { it.id == id }
                if (reservation == null || reservation.appliedLadderId != ladder.id ||
                    reservation.measurementId != ladder.basisMeasurementId
                ) {
                    return ValidationCodes.MISMATCH to "stageLadders[$i].ladderReservationId"
                }
            }
            ladder.goalChangeReservationId?.let { id ->
                if (goalChangeReservations.none { it.id == id }) {
                    return ValidationCodes.MISMATCH to
                        "stageLadders[$i].goalChangeReservationId"
                }
            }
            ladder.basisRunId?.let { id ->
                if (runs.none { it.id == id }) return ValidationCodes.MISMATCH to "stageLadders[$i].basisRunId"
            }
            ladder.basisMeasurementId?.let { id ->
                if (id !in measurementIds) return ValidationCodes.MISMATCH to "stageLadders[$i].basisMeasurementId"
            }
        }
        if (weeklyRunGuides.map { it.weekStart }.distinct().size != weeklyRunGuides.size) {
            return ValidationCodes.DUPLICATE to "weeklyRunGuides.weekStart"
        }
        weeklyRunGuides.forEachIndexed { i, guide ->
            guide.recognizedRunIds.forEach { id ->
                val run = runs.singleOrNull { it.id == id }
                if (run == null || !run.kind.isStageRun || run.judgement.stageRunRecognized != true ||
                    run.start.belongingWeek != guide.weekStart
                ) {
                    return ValidationCodes.MISMATCH to "weeklyRunGuides[$i].recognizedRunIds"
                }
            }
        }
        stageState?.let { state ->
            if (measurements.none { it.id == state.assessmentId && it.valid }) return ValidationCodes.MISMATCH to "stageState.assessmentId"
            val ladderIds = ladderReservations.mapNotNull { it.appliedLadderId } + ladderReplacements.map { it.newLadderId }
            if (state.ladderId !in ladderIds) return ValidationCodes.MISMATCH to "stageState.ladderId"
            // 002는 프로필을 즉시 저장하고 004는 다음 조회·출발 준비에서 사다리를 맞춘다.
            // 그 사이에는 프로필 축이 달라도 유효하다. 상태는 아래에서 자신의 사다리와 대조한다.
            if (stageLadders.isNotEmpty()) {
                val ladder = stageLadders.singleOrNull { it.id == state.ladderId }
                if (ladder == null || ladder.axis != state.axis || ladder.firstStageNumber != state.firstStageNumber ||
                    ladder.firstStageGoal != state.firstStageGoal ||
                    state.currentStageNumber !in ladder.firstStageNumber..ladder.maxStageNumber
                ) {
                    return ValidationCodes.MISMATCH to "stageState.ladderId"
                }
            }
            weeklyRunGuides.singleOrNull { it.weekStart == state.belongingWeek }?.let { guide ->
                if (guide.completedRuns != state.weeklyCompletedRuns) return ValidationCodes.MISMATCH to "stageState.weeklyCompletedRuns"
            }
        }
        mutationReplays.forEachIndexed { i, replay ->
            if (runs.none { it.id == replay.run.id }) return ValidationCodes.MISMATCH to "mutationReplays[$i].run.id"
        }
        return null
    }

    /** 1.6.0 여정 참조(data-model 4·4-1·6·10·11절). 여정이 없는 1.6.0 전 기록은 여정 필드도 비어 있어야 한다. */
    private fun journeyReferenceError(): Pair<String, String>? {
        val byId = journeys.associateBy { it.id }
        if (journeys.count { it.endedAt == null } > 1) return ValidationCodes.DUPLICATE to "journeys.endedAt"
        val ladderIds = ladderReservations.mapNotNull { it.appliedLadderId } + ladderReplacements.map { it.newLadderId }
        val measurementIds = measurements.filter { it.valid }.map { it.id }.toSet()
        journeys.forEachIndexed { i, journey ->
            if (journey.ladderId !in ladderIds) return ValidationCodes.MISMATCH to "journeys[$i].ladderId"
            val basisFound =
                when (journey.startBasis) {
                    JourneyStartBasis.MEASUREMENT -> {
                        journey.startBasisId in measurementIds
                    }

                    JourneyStartBasis.PREVIOUS_JOURNEY -> {
                        byId[journey.startBasisId]?.endedAt != null
                    }

                    JourneyStartBasis.GOAL_CHANGE -> {
                        journey.startBasisId == null || runs.any { it.id == journey.startBasisId } ||
                            journey.startBasisId in measurementIds
                    }
                }
            if (!basisFound) return ValidationCodes.MISMATCH to "journeys[$i].startBasisId"
        }

        stageState?.let { state ->
            val active = journeys.singleOrNull { it.endedAt == null }
            if (state.journeyId != active?.id) return ValidationCodes.MISMATCH to "stageState.journeyId"
            if (active != null &&
                (
                    active.kind != state.journeyKind || active.ladderId != state.ladderId || active.axis != state.axis ||
                        state.currentStageNumber > active.stageCount
                )
            ) {
                return ValidationCodes.MISMATCH to "stageState.journeyId"
            }
        }

        runs.forEachIndexed { i, run ->
            val id = run.start.journeyId ?: return@forEachIndexed
            val journey = byId[id] ?: return ValidationCodes.MISMATCH to "runs[$i].start.journeyId"
            val stages = listOfNotNull(run.start.currentStageNumber, run.start.selectedStageNumber, run.start.challengeStageNumber)
            if (journey.kind != run.start.journeyKind || journey.ladderId != run.start.ladderId || journey.axis != run.start.axis ||
                stages.any { it > journey.stageCount }
            ) {
                return ValidationCodes.MISMATCH to "runs[$i].start.journeyId"
            }
            val ended = journey.endedAt
            if (run.startedAt.isBefore(journey.startedAt) || (ended != null && run.startedAt.isAfter(ended))) {
                return ValidationCodes.OUT_OF_RANGE to "runs[$i].startedAt"
            }
        }

        ladderReservations.forEachIndexed { i, reservation ->
            val id = reservation.appliedJourneyId ?: return@forEachIndexed
            val journey = byId[id]
            if (journey == null || journey.ladderId != reservation.appliedLadderId || journey.kind != reservation.journeyKind) {
                return ValidationCodes.MISMATCH to "ladderReservations[$i].appliedJourneyId"
            }
        }

        ladderReplacements.forEachIndexed { i, history ->
            val newId = history.newJourneyId ?: return@forEachIndexed
            val next = byId[newId]
            if (next == null || next.ladderId != history.newLadderId || next.kind != history.newJourneyKind) {
                return ValidationCodes.MISMATCH to "ladderReplacements[$i].newJourneyId"
            }
            val previous = history.previousJourneyId?.let { byId[it] }
            if (previous == null || previous.ladderId != history.previousLadderId || previous.endedAt != history.appliedAt ||
                previous.endReason?.name != history.reason.name
            ) {
                return ValidationCodes.MISMATCH to "ladderReplacements[$i].previousJourneyId"
            }
        }
        return null
    }

    /**
     * repository port로 표본을 넣는다. 순서는 동의 → profile → 측정·stage → run이다.
     * port로 표현할 수 없는 값(StageState, 사다리 예약·이력, 목표 변경 예약, 동의 원본 id·시각)은
     * [SampleRepositories.foundation]이 있으면 그대로 넣고, 없으면 건너뛰고 [SeedResult.skipped]에 남긴다.
     * foundation 없이 넣은 동의는 repository가 새 id를 주므로 run의 동의 참조를 그 id로 바꿔 넣는다.
     */
    suspend fun seedInto(repositories: SampleRepositories): DomainResult<SeedResult> {
        val skipped = mutableListOf<String>()
        val consentIds = mutableMapOf<Id, Id>()
        val foundation = repositories.foundation

        if (foundation != null) {
            foundation.putConsents(consents)
            consents.forEach { consentIds[it.id] = it.id }
        } else {
            for (record in consents.sortedBy { it.agreedAt }) {
                val saved = repositories.consent.record(record.kind, record.textVersion).orReturn { return it }
                consentIds[record.id] = saved.id
                if (record.withdrawn) repositories.consent.withdraw(saved.id).orReturn { return it }
            }
            if (consents.isNotEmpty()) skipped += "consents: 원본 id·동의 시각 대신 repository가 만든 값을 쓴다"
        }

        repositories.profile.patch(profile.toPatch()).orReturn { return it }

        for (measurement in measurements) {
            repositories.stage.saveAssessment(measurement).orReturn { return it }
        }
        if (foundation != null) {
            // 스테이지 상태·예약·이력이 가리키므로 여정을 먼저 넣는다.
            if (journeys.isNotEmpty()) foundation.putJourneys(journeys)
            foundation.putStage(stageState, ladderReservations, ladderReplacements, stageLadders, weeklyRunGuides)
            foundation.putGoalChangeReservations(goalChangeReservations)
        } else {
            if (journeys.isNotEmpty()) skipped += "journeys"
            if (stageState != null) skipped += "stageState"
            if (ladderReservations.isNotEmpty()) skipped += "ladderReservations"
            if (ladderReplacements.isNotEmpty()) skipped += "ladderReplacements"
            if (goalChangeReservations.isNotEmpty()) skipped += "goalChangeReservations"
            if (stageLadders.isNotEmpty()) skipped += "stageLadders"
            if (weeklyRunGuides.isNotEmpty()) skipped += "weeklyRunGuides"
        }
        if (runArrivals.isNotEmpty()) {
            // run을 넣으면 판정 hook이 연속 기록을 바로 계산하므로 도착 시각을 먼저 남긴다.
            foundation?.putRunArrivals(runArrivals) ?: run { skipped += "runArrivals" }
        }

        for (original in runs.sortedBy { it.startedAt }) {
            val run =
                original.copy(
                    start =
                        original.start.copy(
                            aiConsentId = original.start.aiConsentId?.let { consentIds[it] ?: it },
                            trainingConsentId = original.start.trainingConsentId?.let { consentIds[it] ?: it },
                        ),
                )
            seedRun(run, repositories.run, repositories.stage).orReturn { return it }
        }
        return DomainResult.Success(SeedResult(runIds = runs.map { it.id }, consentIds = consentIds, skipped = skipped))
    }

    private suspend fun seedRun(
        run: RunRecord,
        runs: RunRepository,
        stage: StageRepository,
    ): DomainResult<Unit> {
        val request =
            StartRequest(
                runId = run.id,
                kind = run.kind,
                goalSnapshot = run.goalSnapshot,
                mode = run.mode,
                phonePosition = run.phonePosition,
                checkIn = run.checkIn?.let { CheckInInput(it.pain, it.painAreas, it.fatigue, it.recordedAt) },
                weather = run.tracking.weather,
                startedAt = run.startedAt,
                startSnapshot = run.start,
            )
        runs.start(request).orReturn { return it }

        val tracking = run.tracking
        if (run.inProgress) {
            return runs.appendTracking(run.id, tracking.toPatch())
        }

        val supplemented = run.supplementedGroups
        val finishTracking =
            tracking.copy(
                gapSplits = if (TrackingSupplementGroup.GAP in supplemented) emptyList() else tracking.gapSplits,
                fatigueSignals = if (TrackingSupplementGroup.FATIGUE in supplemented) emptyList() else tracking.fatigueSignals,
                fatigueEvaluation = if (TrackingSupplementGroup.FATIGUE in supplemented) null else tracking.fatigueEvaluation,
            )
        // 워치만 달린 run은 013이 넘겨받아 저장하는 경로를 흉내 낸다.
        val origin = if (run.mode == RunMode.WATCH) CompletionOrigin.WATCH_TRANSFER else CompletionOrigin.LOCAL_FINISH
        runs.finish(run.id, TrackingResult(finishTracking), origin).orReturn { return it }

        run.report?.let { runs.supplementReport(run.id, ReportResult(it)).orReturn { failure -> return failure } }
        if (TrackingSupplementGroup.GAP in supplemented) {
            val gapSource = run.report?.gapSource ?: return validationFailure(ValidationCodes.REQUIRED, "report.gapSource")
            runs.supplementTracking(run.id, TrackingSupplement.Gap(tracking.gapSplits, gapSource)).orReturn { return it }
        }
        if (TrackingSupplementGroup.FATIGUE in supplemented) {
            val evaluation = tracking.fatigueEvaluation ?: return validationFailure(ValidationCodes.REQUIRED, "tracking.fatigueEvaluation")
            runs.supplementTracking(run.id, TrackingSupplement.Fatigue(tracking.fatigueSignals, evaluation)).orReturn { return it }
        }
        if (run.judgement.status != JudgementStatus.PENDING) {
            stage.finalizeJudgement(run.id, StageDecision(run.judgement, stageState = null)).orReturn { return it }
        }
        return DomainResult.Success(Unit)
    }
}

/**
 * 여정·규칙 버전 등 1.6.0 필드를 뗀 1.6.0 전 기록 표본. 이전 기록 기준으로 수치를 맞춘 011 표본처럼
 * 스테이지 시나리오를 틀로만 빌려 쓰는 곳이 쓴다. 여정 전환 이력은 1.6.0 전 값으로 바꿀 수 없어 그대로 둔다.
 */
internal fun SampleBundle.withoutJourneys(): SampleBundle =
    copy(
        journeys = emptyList(),
        stageState = stageState?.copy(journeyId = null, journeyKind = null),
        measurements = measurements.map { it.copy(stageRuleVersion = null) },
        ladderReservations = ladderReservations.map { it.copy(appliedJourneyId = null, journeyKind = null) },
        runs =
            runs.map {
                it.copy(
                    start = it.start.copy(journeyId = null, journeyKind = null, stageRuleVersion = null),
                    tracking = it.tracking.copy(maxContinuousDistanceMeters = null),
                    report = it.report?.copy(fixedTimeDistanceMeasurement = null),
                )
            },
    )

/** [SampleBundle.seedInto]가 쓰는 repository 묶음. */
data class SampleRepositories(
    val profile: ProfileRepository,
    val stage: StageRepository,
    val run: RunRepository,
    val consent: ConsentRepository,
    val foundation: FoundationSeedWriter? = null,
)

/**
 * port로 넣을 수 없는 기반 상태를 그대로 넣는 통로. 004·003이 만드는 값이라 공개 port에는 쓰기 메서드가 없다.
 * InMemory repository가 구현하고, debug 주입은 Room 구현이 생기면 같은 인터페이스로 붙인다.
 */
interface FoundationSeedWriter {
    suspend fun putConsents(records: List<ConsentRecord>)

    suspend fun putStage(
        state: StageState?,
        reservations: List<LadderReservation>,
        replacements: List<LadderReplacementHistory>,
        stageLadders: List<StageLadder> = emptyList(),
        weeklyRunGuides: List<WeeklyRunGuide> = emptyList(),
    )

    suspend fun putGoalChangeReservations(reservations: List<GoalChangeReservation>)

    /** 012 run 도착 시각. 연속 기록을 쓰지 않는 구현은 무시한다. */
    suspend fun putRunArrivals(arrivals: Map<RunId, Instant>) {}

    /** 1.6.0 여정. [putStage]보다 먼저 부른다. 여정을 저장하지 않는 구현은 무시한다. */
    suspend fun putJourneys(journeys: List<Journey>) {}
}

data class SeedResult(
    val runIds: List<RunId>,
    // bundle 동의 id → 저장된 동의 id. foundation으로 넣었으면 같은 값이다.
    val consentIds: Map<Id, Id>,
    // 넣지 못했거나 원본과 다르게 넣은 항목.
    val skipped: List<String>,
)

private inline fun <T> DomainResult<T>.orReturn(onFailure: (DomainResult.Failure) -> Nothing): T =
    when (this) {
        is DomainResult.Success -> value
        is DomainResult.Failure -> onFailure(this)
    }

private fun UserProfile.toPatch(): ProfilePatch =
    ProfilePatch(
        experience = Patch.Set(experience),
        continuousRunAnswerMinutes = Patch.Set(continuousRunAnswerMinutes),
        axis = Patch.Set(axis),
        targetDistanceMeters = Patch.Set(targetDistanceMeters),
        goal = Patch.Set(goal),
        weeklyFrequency = Patch.Set(weeklyFrequency),
        currentWeightKg = Patch.Set(currentWeightKg),
        birthYear = Patch.Set(birthYear),
        defaultRunMode = Patch.Set(defaultRunMode),
        defaultPhonePosition = Patch.Set(defaultPhonePosition),
        notificationTime = Patch.Set(notificationTime),
        notificationDays = Patch.Set(notificationDays),
        friendNotificationPublic = Patch.Set(friendNotificationPublic),
        friendNotificationReceive = Patch.Set(friendNotificationReceive),
        friendSharePromptedAt = friendSharePromptedAt?.let { Patch.Set(it) } ?: Patch.Keep,
        heightCm = Patch.Set(heightCm),
        sex = Patch.Set(sex),
        weeklyReportNotificationReceive = Patch.Set(weeklyReportNotificationReceive),
    )

private fun com.learnrun.core.domain.model.run.Tracking.toPatch(): TrackingPatch =
    TrackingPatch(
        elapsedMs = elapsedMs,
        movingMs = movingMs,
        maxContinuousMovingMs = maxContinuousMovingMs,
        durationGoalAchieved = durationGoalAchieved,
        distanceMeters = distanceMeters,
        averagePaceSecPerKm = averagePaceSecPerKm,
        stepCount = stepCount,
        routePoints = routePoints,
        splits = splits,
        cadenceSamples = cadenceSamples,
        pauses = pauses,
        weather = weather,
        heartRateSamples = heartRateSamples.orEmpty(),
        fatigueSignals = fatigueSignals,
        voiceLogs = voiceLogs,
        segments = segments,
        goalCompletedAt = goalCompletedAt,
        cadenceValid = cadenceValid,
        trackingRuleVersion = trackingRuleVersion,
    )
