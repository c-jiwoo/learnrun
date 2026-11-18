package com.learnrun.feature.assessment.recommend

import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.assessment.model.LadderRecommendation
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.feature.assessment.FakeAssessmentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

// T042·T096·T123: 첫 여정 화면 ViewModel. 대기 제안만 "시작"할 수 있고, 중간 목표는 가장 어려운 값을 기본으로 골라 둔다(US2 AS2·AS10).
@OptIn(ExperimentalCoroutinesApi::class)
class LadderRecommendViewModelTest {
    private val repository = FakeAssessmentRepository()
    private val reservationId = id(1)
    private val options =
        listOf(Goal(Axis.DURATION, durationMs = 300_000), Goal(Axis.DURATION, durationMs = 600_000))

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `대기 제안은 여정 종류·1단계 목표·이유·페이스를 보여 준다`() {
        repository.proposals.value = mapOf(reservationId to proposal())
        val vm = LadderRecommendViewModel(repository, reservationId)

        val state = vm.state.value as LadderRecommendUiState.Ready
        assertEquals(JourneyKind.HOLD, state.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 162_000), state.firstGoal)
        assertEquals(PaceRange(385.0, 415.0), state.pace)
        assertEquals(false, state.reassessment)
    }

    @Test
    fun `중간 목표 후보가 있으면 가장 어려운 값을 기본으로 고르고 시작할 때 넘긴다`() {
        repository.proposals.value = mapOf(reservationId to proposal(options))
        val vm = LadderRecommendViewModel(repository, reservationId)

        assertEquals(options, (vm.state.value as LadderRecommendUiState.Ready).intermediateOptions)
        assertEquals(options.last(), (vm.state.value as LadderRecommendUiState.Ready).selectedIntermediate)
        vm.onSelectIntermediate(options.first())
        vm.onStart()

        assertEquals(listOf(reservationId to options.first()), repository.started)
        assertTrue(vm.done.value)
    }

    @Test
    fun `중간 목표 후보가 없으면 고를 값 없이 시작한다`() {
        repository.proposals.value = mapOf(reservationId to proposal())
        val vm = LadderRecommendViewModel(repository, reservationId)

        assertEquals(emptyList<Goal>(), (vm.state.value as LadderRecommendUiState.Ready).intermediateOptions)
        vm.onSelectIntermediate(options.first())
        vm.onStart()

        assertEquals(listOf(reservationId to null), repository.started)
    }

    @Test
    fun `저장하지 못하면 다시 시작할 수 있게 둔다`() {
        repository.proposals.value = mapOf(reservationId to proposal())
        repository.startResult = DomainResult.Failure(DomainError.Unavailable())
        val vm = LadderRecommendViewModel(repository, reservationId)

        vm.onStart()

        val state = vm.state.value as LadderRecommendUiState.Ready
        assertTrue(state.failed)
        assertEquals(false, state.choosing)
        assertEquals(false, vm.done.value)
    }

    @Test
    fun `늘리기는 가장 먼 거리를 0_5km 내린 값에서 시작하는 조절기로 고르고 고른 값으로 시작한다`() {
        // T192: 004 FR-010(2026-11-10). 닿을 수 있는 가장 먼 거리 6.2km는 6km로 내려 시작한다.
        val extend = { meters: Double -> Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = meters) }
        val range = JourneyGoalRange(extend(4_300.0), extend(6_200.0), JourneyGoalUnit.TENTH_KM)
        repository.proposals.value =
            mapOf(
                reservationId to
                    proposal(listOf(extend(6_200.0))).let {
                        it.copy(
                            recommendation =
                                it.recommendation!!.copy(
                                    kind = JourneyKind.EXTEND,
                                    finalTarget = extend(10_000.0),
                                    goalInputRange = range,
                                ),
                        )
                    },
            )
        val vm = LadderRecommendViewModel(repository, reservationId)

        val state = vm.state.value as LadderRecommendUiState.Ready
        val steps = requireNotNull(state.goalSteps)
        assertEquals(listOf(4_500.0, 5_000.0, 5_500.0, 6_000.0), steps.values.map { it.distanceMeters })
        assertEquals(extend(6_000.0), state.selectedIntermediate)

        vm.onStepGoal(extend(5_500.0))
        assertEquals(extend(5_500.0), (vm.state.value as LadderRecommendUiState.Ready).selectedIntermediate)
        // 조절기 값이 아니면 무시한다.
        vm.onStepGoal(extend(5_300.0))
        assertEquals(extend(5_500.0), (vm.state.value as LadderRecommendUiState.Ready).selectedIntermediate)

        vm.onStart()
        assertEquals(listOf(reservationId to extend(5_500.0)), repository.started)
    }

    // S15P31E104-614: 넣은 최종 목표가 1단계보다 쉬워 닿을 수 있는 후보로 바꿨으면 그 안내를 켜고, 닿지 않음 안내와 구분한다.
    @Test
    fun `늘리기 최종 목표가 1단계 거리보다 짧으면 쉬워서 바꿈 안내만 켠다`() {
        val extend = { meters: Double -> Goal(Axis.DURATION, durationMs = 1_200_000, distanceMeters = meters) }
        val proposal = journeyProposal(JourneyKind.EXTEND, first = extend(1_800.0), final = extend(1_500.0), candidate = extend(2_300.0))
        repository.proposals.value = mapOf(reservationId to proposal)
        val vm = LadderRecommendViewModel(repository, reservationId)

        val state = vm.state.value as LadderRecommendUiState.Ready
        assertTrue(state.easierNotice)
        assertFalse(state.unreachableNotice)
        assertEquals(extend(2_300.0), state.selectedIntermediate)
    }

    @Test
    fun `늘리기 최종 목표가 닿지 않으면 닿지 않음 안내만 켠다`() {
        val extend = { meters: Double -> Goal(Axis.DURATION, durationMs = 1_200_000, distanceMeters = meters) }
        val proposal = journeyProposal(JourneyKind.EXTEND, first = extend(1_800.0), final = extend(8_000.0), candidate = extend(2_300.0))
        repository.proposals.value = mapOf(reservationId to proposal)
        val vm = LadderRecommendViewModel(repository, reservationId)

        val state = vm.state.value as LadderRecommendUiState.Ready
        assertTrue(state.unreachableNotice)
        assertFalse(state.easierNotice)
    }

    @Test
    fun `줄이기 목표 기록이 1단계 기록보다 느리면 쉬워서 바꿈 안내만 켠다`() {
        val reduce = { ms: Long -> Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = ms) }
        val proposal =
            journeyProposal(JourneyKind.REDUCE, first = reduce(1_800_000), final = reduce(1_920_000), candidate = reduce(1_620_000))
        repository.proposals.value = mapOf(reservationId to proposal)
        val vm = LadderRecommendViewModel(repository, reservationId)

        val state = vm.state.value as LadderRecommendUiState.Ready
        assertTrue(state.easierNotice)
        assertFalse(state.unreachableNotice)
        assertEquals(reduce(1_620_000), state.selectedIntermediate)
    }

    @Test
    fun `줄이기 목표 기록이 1단계와 같아도 쉬워서 바꿈이고 닿는 목표면 두 안내 모두 끈다`() {
        val reduce = { ms: Long -> Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = ms) }
        val sameProposal =
            journeyProposal(JourneyKind.REDUCE, first = reduce(1_800_000), final = reduce(1_800_000), candidate = reduce(1_620_000))
        repository.proposals.value = mapOf(reservationId to sameProposal)
        val same = LadderRecommendViewModel(repository, reservationId).state.value as LadderRecommendUiState.Ready
        assertTrue(same.easierNotice)
        assertFalse(same.unreachableNotice)

        val ownProposal =
            journeyProposal(JourneyKind.REDUCE, first = reduce(1_800_000), final = reduce(1_680_000), candidate = reduce(1_680_000))
        repository.proposals.value = mapOf(reservationId to ownProposal)
        val own = LadderRecommendViewModel(repository, reservationId).state.value as LadderRecommendUiState.Ready
        assertFalse(own.easierNotice)
        assertFalse(own.unreachableNotice)
    }

    @Test
    fun `이미 시작하거나 취소된 제안은 시작할 수 없다`() {
        repository.proposals.value =
            mapOf(
                reservationId to proposal().let { it.copy(reservation = it.reservation.copy(status = LadderReservationStatus.CANCELLED)) },
            )

        val vm = LadderRecommendViewModel(repository, reservationId)

        assertEquals(LadderRecommendUiState.Unavailable, vm.state.value)
    }

    private fun proposal(intermediateOptions: List<Goal> = emptyList()): LadderProposal {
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
                recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 162_000),
                reason = "3분을 쉬지 않고 달렸으니 2분 42초부터 늘려 가요",
                recommendedPace = PaceRange(385.0, 415.0),
                choice = null,
                selectedFirstGoal = null,
                selectedAt = null,
                boundary = ReservationBoundary.INITIAL_SELECTION,
                status = LadderReservationStatus.AWAITING_SELECTION,
                appliedLadderId = null,
                startStageNumber = null,
                appliedAt = null,
                appliedWeek = null,
                journeyKind = JourneyKind.HOLD,
            )
        val recommendation =
            LadderRecommendation(
                kind = JourneyKind.HOLD,
                fixedValue = Goal(Axis.DURATION, durationMs = 1_800_000),
                finalTarget = null,
                firstGoal = reservation.recommendedFirstGoal,
                reason = reservation.reason,
                pace = reservation.recommendedPace,
                intermediateOptions = intermediateOptions,
                defaultIntermediate = intermediateOptions.lastOrNull(),
            )
        return LadderProposal(reservation, measurement, recommendation, currentStage = null)
    }

    // 늘리기·줄이기 제안. 1단계 목표·넣은 최종 목표·후보(004가 고른 기본값) 하나를 둔다.
    private fun journeyProposal(
        kind: JourneyKind,
        first: Goal,
        final: Goal,
        candidate: Goal,
    ): LadderProposal =
        proposal(listOf(candidate)).let {
            it.copy(
                reservation = it.reservation.copy(recommendedFirstGoal = first, journeyKind = kind),
                recommendation = it.recommendation!!.copy(kind = kind, firstGoal = first, finalTarget = final),
            )
        }

    private fun id(n: Int) = Id(UUID.fromString("dddddddd-dddd-4ddd-8ddd-%012d".format(n)))
}
