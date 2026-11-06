package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.isSuccess
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first

/**
 * 순수 단위 테스트용 [StageRepository]. 단계·사다리 계산은 [ruleEngine](004 또는 fake)에 맡긴다.
 * 판정은 [runs]의 run에 runId 기준 한 번만 쓴다.
 */
class InMemoryStageRepository(
    private val owner: UserId,
    private val clock: Clock,
    private val runs: InMemoryRunRepository,
    private val ruleEngine: StageRuleEngine? = null,
    private val profiles: ProfileRepository? = null,
) : StageRepository {
    private val state = MutableStateFlow<StageState?>(null)
    private val reservations = MutableStateFlow<List<LadderReservation>>(emptyList())
    private val measurements = MutableStateFlow<List<MeasurementResult>>(emptyList())
    private val replacements = MutableStateFlow<List<LadderReplacementHistory>>(emptyList())
    private val ladders = MutableStateFlow<List<StageLadder>>(emptyList())
    private val guides = MutableStateFlow<List<WeeklyRunGuide>>(emptyList())

    val measurementResults: StateFlow<List<MeasurementResult>> = measurements.asStateFlow()
    val replacementHistory: StateFlow<List<LadderReplacementHistory>> = replacements.asStateFlow()
    val stageLadders: StateFlow<List<StageLadder>> = ladders.asStateFlow()
    val weeklyRunGuides: StateFlow<List<WeeklyRunGuide>> = guides.asStateFlow()

    override fun observe(): Flow<StageState?> = state.asStateFlow()

    override fun observeReservations(): Flow<List<LadderReservation>> = reservations.asStateFlow()

    /** port로는 만들 수 없는 기반 상태를 그대로 넣는다. */
    fun put(
        state: StageState?,
        reservations: List<LadderReservation>,
        replacements: List<LadderReplacementHistory>,
        stageLadders: List<StageLadder> = emptyList(),
        weeklyRunGuides: List<WeeklyRunGuide> = emptyList(),
    ) {
        require(stageLadders.all { it.userId == owner && it.validate().isSuccess })
        require(weeklyRunGuides.all { it.userId == owner && it.validate().isSuccess })
        val mergedLadders = ladders.value.associateBy { it.id }.toMutableMap()
        stageLadders.forEach { ladder ->
            val existing = mergedLadders[ladder.id]
            require(existing == null || existing == ladder) { "같은 id의 사다리는 덮어쓸 수 없다" }
            mergedLadders[ladder.id] = ladder
        }
        val mergedGuides = guides.value.associateBy { it.weekStart }.toMutableMap()
        weeklyRunGuides.forEach { guide ->
            val existing = mergedGuides[guide.weekStart]
            mergedGuides[guide.weekStart] = existing?.copy(
                recognizedRunIds = existing.recognizedRunIds + guide.recognizedRunIds,
                lowerStageSuggestedAt = existing.lowerStageSuggestedAt ?: guide.lowerStageSuggestedAt,
                revision = maxOf(existing.revision, guide.revision),
                updatedAt = maxOf(existing.updatedAt, guide.updatedAt),
            ) ?: guide
        }
        ladders.value = mergedLadders.values.toList()
        guides.value = mergedGuides.values.sortedBy { it.weekStart }
        this.state.value =
            state?.let { current ->
                val guide = if (weeklyRunGuides.isEmpty()) null else mergedGuides[current.belongingWeek]
                if (guide == null) current else current.copy(weeklyCompletedRuns = guide.completedRuns)
            }
        this.reservations.value = reservations
        this.replacements.value = replacements
    }

    override suspend fun saveAssessment(result: MeasurementResult): DomainResult<Unit> {
        val existing = measurements.value.firstOrNull { it.runId == result.runId }
        if (existing != null) {
            return if (existing ==
                result
            ) {
                DomainResult.Success(Unit)
            } else {
                DomainResult.Failure(DomainError.Conflict(ASSESSMENT_ALREADY_SAVED))
            }
        }
        return result.validate().map { measurements.value = measurements.value + it }
    }

    override suspend fun selectLadder(
        reservationId: Id,
        choice: LadderChoice,
        journeyGoal: Goal?,
        longestContinuous: ContinuousSegment?,
    ): DomainResult<StageState?> {
        val reservation =
            reservations.value.firstOrNull { it.id == reservationId }
                ?: return DomainResult.Failure(DomainError.Conflict(RESERVATION_NOT_FOUND))
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) {
            return validationFailure(ValidationCodes.INVALID_TRANSITION, "status")
        }
        val now = clock.now()
        if (reservation.boundary == ReservationBoundary.NEXT_STAGE_RUN) {
            // 재측정 선택은 예약 상태만 바꾼다. 쉬운 목표 계산은 004 몫이라 추천 목표를 그대로 둔다.
            val keep = choice == LadderChoice.KEEP
            // KEEP은 현재 목표를 복사한다(data-model 10절).
            val keptGoal = state.value?.maintenanceGoal ?: reservation.recommendedFirstGoal
            val selected =
                reservation.copy(
                    choice = choice,
                    selectedFirstGoal = if (keep) keptGoal else reservation.recommendedFirstGoal,
                    selectedAt = now,
                    status = if (keep) LadderReservationStatus.KEPT else LadderReservationStatus.RESERVED,
                )
            return replaceReservation(selected).map { null }
        }
        if (choice == LadderChoice.KEEP) return validationFailure(ValidationCodes.NOT_ALLOWED, "choice")
        val engine = ruleEngine ?: return DomainResult.Failure(DomainError.Unavailable())
        val frequency =
            profiles?.observe()?.first()?.weeklyFrequency
                ?: return validationFailure(ValidationCodes.REQUIRED, "weeklyFrequency")
        if (frequency !in UserProfile.WEEKLY_FREQUENCY) return validationFailure(ValidationCodes.OUT_OF_RANGE, "weeklyFrequency")
        val zone = clock.zoneId()
        val applicationClock =
            object : Clock {
                override fun now() = now

                override fun zoneId() = zone
            }
        val ladder = engine.createInitialLadder(reservation, choice, frequency, applicationClock, journeyGoal, longestContinuous)
        val week = ladder.firstGuide.weekStart
        val newState =
            StageState(
                userId = owner,
                currentStageNumber = ladder.firstStageNumber,
                reachedAt = now,
                axis = reservation.axis,
                maintenanceGoal = ladder.firstStageGoal,
                challengeGoal = ladder.challengeGoal,
                targetPace = ladder.targetPace,
                ladderId = ladder.ladderId,
                firstStageNumber = ladder.firstStageNumber,
                firstStageGoal = ladder.firstStageGoal,
                assessmentId = reservation.measurementId,
                weeklyCompletedRuns = 0,
                belongingWeek = week,
            )
        val applied =
            reservation.copy(
                choice = choice,
                selectedFirstGoal = ladder.firstStageGoal,
                selectedAt = now,
                status = LadderReservationStatus.APPLIED,
                appliedLadderId = ladder.ladderId,
                startStageNumber = ladder.firstStageNumber,
                appliedAt = now,
                appliedWeek = week,
            )
        // 예약 APPLIED와 첫 StageState는 둘 다 맞을 때만 같이 저장한다.
        val validState = newState.validate()
        if (validState is DomainResult.Failure) return validState
        val validReservation = applied.validate()
        if (validReservation is DomainResult.Failure) return validReservation
        replaceReservation(applied)
        state.value = newState
        return DomainResult.Success(newState)
    }

    override suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot> {
        ruleEngine?.let { engine ->
            val decision = engine.prepare(state.value, reservations.value, clock)
            state.value = decision.stageState
            reservations.value = decision.reservations
            decision.replacement?.let { replacements.value = replacements.value + it }
        }
        // 시작 snapshot 조립(체중·동의 복사)은 005·004 구현이 한다. 여기서는 받은 값을 확인만 한다.
        val snapshot = request.startSnapshot ?: return validationFailure(ValidationCodes.REQUIRED, "startSnapshot")
        return snapshot.validate()
    }

    override suspend fun finalizeJudgement(
        runId: RunId,
        result: StageDecision,
    ): DomainResult<Unit> {
        val run = runs.find(runId) ?: return DomainResult.Failure(DomainError.Conflict(InMemoryRunRepository.RUN_NOT_FOUND))
        // 이미 최종 상태면 아무것도 하지 않는다(runId 기준 한 번).
        if (run.judgement.status != JudgementStatus.PENDING) return DomainResult.Success(Unit)
        val saved = runs.updateJudgement(runId, result.judgement)
        if (saved.isSuccess) result.stageState?.let { state.value = it }
        return saved
    }

    private fun replaceReservation(updated: LadderReservation): DomainResult<Unit> =
        updated.validate().map { valid ->
            reservations.value = reservations.value.map { if (it.id == valid.id) valid else it }
        }

    companion object {
        const val ASSESSMENT_ALREADY_SAVED = "ASSESSMENT_ALREADY_SAVED"
        const val RESERVATION_NOT_FOUND = "RESERVATION_NOT_FOUND"
    }
}
