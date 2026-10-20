package com.learnrun.feature.assessment.result

import com.learnrun.core.domain.assessment.AssessmentOutcome
import com.learnrun.core.domain.assessment.InvalidStreakAdvisor
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.feature.assessment.FakeAssessmentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

// T041: 결과 화면 ViewModel. 체감 강도 전에는 저장하지 않고, 무효는 체감 강도 없이 바로 저장한다(FR-011, research R11).
@OptIn(ExperimentalCoroutinesApi::class)
class AssessmentResultViewModelTest {
    private val runId = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000041"))
    private val repository = FakeAssessmentRepository()

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun computation(
        valid: Boolean = true,
        reason: InvalidReason? = null,
    ) = MeasurementComputation(
        sustainedMs = 1_200_000,
        distanceMeters = 2_857.1,
        comfortablePaceSecPerKm = 420.0,
        endReason = MeasurementEndReason.USER,
        valid = valid,
        invalidReason = reason,
        estimatedTargetTimeMs = null,
    )

    @Test
    fun `유효 측정은 측정값을 보여 주고 체감 강도를 고르기 전에는 저장하지 않는다`() {
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.FIRST, computation(), null))
        val vm = AssessmentResultViewModel(repository, runId)

        vm.onNext()

        val state = vm.state.value as AssessmentResultUiState.Valid
        assertEquals(1_200_000, state.sustainedMs)
        assertNull(state.selectedExertion)
        assertEquals(emptyList<Any>(), repository.savedValid)
    }

    @Test
    fun `체감 강도를 고르고 다음을 누르면 저장하고 제안 화면으로 보낸다`() {
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.FIRST, computation(), null))
        val reservation = reservation()
        repository.saveValidResult = DomainResult.Success(reservation)
        val vm = AssessmentResultViewModel(repository, runId)

        vm.onExertionSelected(4)
        vm.onNext()

        assertEquals(listOf(runId to 4), repository.savedValid)
        assertEquals(reservation.id, vm.proposal.value)
    }

    @Test
    fun `004 규칙이 없어 저장하지 못하면 이유를 보여 준다`() {
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.FIRST, computation(), null))
        repository.saveValidResult = DomainResult.Failure(DomainError.Unavailable())
        val vm = AssessmentResultViewModel(repository, runId)

        vm.onExertionSelected(3)
        vm.onNext()

        assertEquals(ResultProblem.RULES_UNAVAILABLE, (vm.state.value as AssessmentResultUiState.Valid).problem)
        assertNull(vm.proposal.value)
    }

    @Test
    fun `과거 체중 목표 측정에는 사다리 추천 불가를 안내한다`() {
        repository.outcome = DomainResult.Success(AssessmentOutcome(runId, MeasurementType.FIRST, computation(), null))
        repository.saveValidResult = DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "axis"))
        val vm = AssessmentResultViewModel(repository, runId)

        vm.onExertionSelected(3)
        vm.onNext()

        assertEquals(ResultProblem.GOAL_UNAVAILABLE, (vm.state.value as AssessmentResultUiState.Valid).problem)
        assertNull(vm.proposal.value)
        vm.onExertionSelected(4)
        vm.onNext()
        assertEquals(ResultProblem.GOAL_UNAVAILABLE, (vm.state.value as AssessmentResultUiState.Valid).problem)
        assertEquals(listOf(runId to 3), repository.savedValid)
    }

    @Test
    fun `무효 측정은 체감 강도를 묻지 않고 바로 저장한다`() {
        repository.outcome =
            DomainResult.Success(
                AssessmentOutcome(runId, MeasurementType.FIRST, computation(valid = false, reason = InvalidReason.SHORT_DISTANCE), null),
            )

        val vm = AssessmentResultViewModel(repository, runId)

        assertEquals(
            AssessmentResultUiState.Invalid(InvalidReason.SHORT_DISTANCE, InvalidStreakAdvisor.single(InvalidReason.SHORT_DISTANCE)),
            vm.state.value,
        )
        assertEquals(listOf(runId), repository.savedInvalid)
    }

    @Test
    fun `run이 없으면 찾지 못했다고 보여 준다`() {
        val vm = AssessmentResultViewModel(repository, runId)

        assertEquals(AssessmentResultUiState.Missing, vm.state.value)
    }

    private fun reservation() =
        LadderReservation(
            id = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000042")),
            userId = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000043")),
            measurementId = Id(UUID.fromString("cccccccc-cccc-4ccc-8ccc-000000000044")),
            axis = Axis.DURATION,
            goal = null,
            recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 840_000),
            reason = "20분을 쉬지 않고 달렸으니 14분부터 시작해요",
            recommendedPace = PaceRange(405.0, 435.0),
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = ReservationBoundary.INITIAL_SELECTION,
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
        )
}
