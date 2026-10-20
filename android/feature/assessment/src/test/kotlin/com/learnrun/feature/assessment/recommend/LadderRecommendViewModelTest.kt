package com.learnrun.feature.assessment.recommend

import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

// T042: 제안 화면 ViewModel. 대기 제안만 고를 수 있고 고르면 끝난다(US2 AS4·AS5).
@OptIn(ExperimentalCoroutinesApi::class)
class LadderRecommendViewModelTest {
    private val repository = FakeAssessmentRepository()
    private val reservationId = id(1)

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `대기 제안은 1단계 목표·이유·페이스와 조금 쉽게 목표를 보여 준다`() {
        repository.proposals.value = mapOf(reservationId to proposal())
        val vm = LadderRecommendViewModel(repository, reservationId)

        val state = vm.state.value as LadderRecommendUiState.Ready
        assertEquals(Goal(Axis.DURATION, durationMs = 960_000), state.firstGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 840_000), state.easierGoal)
        assertEquals(PaceRange(405.0, 435.0), state.pace)
        assertEquals(false, state.reassessment)
    }

    @Test
    fun `고르면 저장소에 선택을 넘기고 끝난다`() {
        repository.proposals.value = mapOf(reservationId to proposal())
        val vm = LadderRecommendViewModel(repository, reservationId)

        vm.onChoose(LadderChoice.EASIER)

        assertEquals(listOf(reservationId to LadderChoice.EASIER), repository.chosen)
        assertTrue(vm.done.value)
    }

    @Test
    fun `저장하지 못하면 다시 고를 수 있게 둔다`() {
        repository.proposals.value = mapOf(reservationId to proposal())
        repository.chooseResult = DomainResult.Failure(DomainError.Unavailable())
        val vm = LadderRecommendViewModel(repository, reservationId)

        vm.onChoose(LadderChoice.DEFAULT)

        val state = vm.state.value as LadderRecommendUiState.Ready
        assertTrue(state.failed)
        assertEquals(false, state.choosing)
        assertEquals(false, vm.done.value)
    }

    @Test
    fun `이미 고르거나 취소된 제안은 고를 수 없다`() {
        repository.proposals.value =
            mapOf(
                reservationId to proposal().let { it.copy(reservation = it.reservation.copy(status = LadderReservationStatus.CANCELLED)) },
            )

        val vm = LadderRecommendViewModel(repository, reservationId)

        assertEquals(LadderRecommendUiState.Unavailable, vm.state.value)
    }

    private fun proposal(): LadderProposal {
        val measurement =
            MeasurementResult(
                id = id(2),
                userId = id(3),
                runId = id(4),
                type = MeasurementType.FIRST,
                configuration = AssessmentConfiguration.COMFORTABLE,
                sustainedMs = 1_200_000,
                distanceMeters = 2_857.1,
                comfortablePaceSecPerKm = 420.0,
                endReason = MeasurementEndReason.USER,
                perceivedExertion = 3,
                valid = true,
                invalidReason = null,
                measuredAt = Instant.parse("2026-10-13T00:00:00Z"),
                axis = Axis.DURATION,
                goal = null,
                estimatedTargetTimeMs = null,
            )
        val reservation =
            LadderReservation(
                id = reservationId,
                userId = id(3),
                measurementId = measurement.id,
                axis = Axis.DURATION,
                goal = null,
                recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 960_000),
                reason = "20분을 쉬지 않고 달렸으니 16분부터 시작해요",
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
        return LadderProposal(reservation, measurement, Goal(Axis.DURATION, durationMs = 840_000), currentStage = null)
    }

    private fun id(n: Int) = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-%012d".format(n)))
}
