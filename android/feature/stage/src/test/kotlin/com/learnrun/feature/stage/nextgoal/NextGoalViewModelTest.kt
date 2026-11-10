package com.learnrun.feature.stage.nextgoal

import androidx.lifecycle.ViewModelStore
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalUnit
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.NextGoalInput
import com.learnrun.core.domain.stage.NextJourneyRepository
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.stage.usecase.PreviewNextJourney
import com.learnrun.feature.stage.usecase.StartNextJourney
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.UUID

// T157·T189: FR-039·FR-040. 다음 목표 정하기는 지금 고정값과 넘겨받은 최종 목표로 채우고, 고른 중간 목표와 다시 잰 측정으로 "시작"한다.
@OptIn(ExperimentalCoroutinesApi::class)
class NextGoalViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val store = ViewModelStore()
    private val fixed = 1_800_000L
    private val defaultInput =
        NextGoalInput(
            Axis.DURATION,
            Goal(Axis.DURATION, durationMs = fixed),
            Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 6_000.0),
        )
    private val plans =
        MutableStateFlow(TodayRunPlan(1, StageReadiness.READY, challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = true)))
    private val reader =
        object : TodayRunPlanReader {
            override fun observe(): Flow<TodayRunPlan> = plans
        }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach
    fun tearDown() {
        store.clear()
        Dispatchers.resetMain()
    }

    @Test
    fun `기본값은 지금 고정값과 최종 목표이고 중간 목표는 가장 큰 값을 고른다`() =
        runTest(dispatcher) {
            val repository = FakeRepository()
            val viewModel = viewModel(repository)
            advanceUntilIdle()

            val state = viewModel.state.value
            assertFalse(state.loading)
            assertEquals("30", state.fixedText)
            assertEquals(defaultInput, state.defaultInput)
            assertTrue(state.longBreak)
            assertEquals(2, state.selectedIntermediate)
            assertEquals(5_000.0, state.shownPreview?.journeyGoal?.distanceMeters)
            assertEquals(defaultInput, repository.previews.single())
            assertTrue(state.canStart)
        }

    @Test
    fun `다른 중간 목표를 고르면 그 값으로 시작하고 다시 잰 측정을 넘긴다`() =
        runTest(dispatcher) {
            val repository = FakeRepository()
            val measurement = Id(UUID.fromString("00400000-0000-4000-8000-000000000157"))
            val viewModel = viewModel(repository, measurement)
            advanceUntilIdle()

            viewModel.onSelectIntermediate(0)
            assertEquals(
                4_500.0,
                viewModel.state.value.shownPreview
                    ?.journeyGoal
                    ?.distanceMeters,
            )
            viewModel.onStart()
            advanceUntilIdle()

            val (input, goal) = repository.starts.single()
            assertEquals(measurement, input.measurementId)
            assertEquals(defaultInput.finalTarget, input.finalTarget)
            assertEquals(4_500.0, goal?.distanceMeters)
            assertTrue(viewModel.state.value.started)
            assertTrue(viewModel.state.value.remeasured)
        }

    @Test
    fun `고정값을 고치면 다시 미리 보고 넘겨받은 최종 목표는 빼며 숫자가 아니면 시작하지 못한다`() =
        runTest(dispatcher) {
            val repository = FakeRepository()
            val viewModel = viewModel(repository)
            advanceUntilIdle()

            viewModel.onFixedChange("40")
            advanceUntilIdle()
            assertEquals(NextGoalInput(Axis.DURATION, Goal(Axis.DURATION, durationMs = 2_400_000)), repository.previews.last())

            viewModel.onFixedChange("abc")
            advanceUntilIdle()
            assertEquals(NextGoalInputError.FIXED_INVALID, viewModel.state.value.inputError)
            assertNull(viewModel.state.value.shownPreview)
            assertFalse(viewModel.state.value.canStart)
        }

    @Test
    fun `늘리기는 가장 먼 거리를 0_5km 내린 값에서 시작하고 조절기로 고른 값으로 시작한다`() =
        runTest(dispatcher) {
            // T192: 004 FR-010(2026-11-10). 6.2km는 6km로 내려 시작하고 0.5km씩 고른다.
            val repository = FakeRepository(stepRange = true)
            val viewModel = viewModel(repository)
            advanceUntilIdle()

            val start =
                viewModel.state.value.shownPreview
                    ?.journeyGoal
            assertEquals(6_000.0, start?.distanceMeters)
            val easier = start!!.copy(distanceMeters = 5_500.0)
            viewModel.onStepGoal(easier)
            assertEquals(
                5_500.0,
                viewModel.state.value.shownPreview
                    ?.journeyGoal
                    ?.distanceMeters,
            )
            // 조절기 값이 아니면 그대로다.
            viewModel.onStepGoal(start.copy(distanceMeters = 5_300.0))
            assertEquals(
                5_500.0,
                viewModel.state.value.shownPreview
                    ?.journeyGoal
                    ?.distanceMeters,
            )

            viewModel.onStart()
            advanceUntilIdle()
            assertEquals(
                5_500.0,
                repository.starts
                    .single()
                    .second
                    ?.distanceMeters,
            )
        }

    @Test
    fun `다음 목표 대기가 아니면 안내하고 시작하지 못한다`() =
        runTest(dispatcher) {
            val repository = FakeRepository(previewFailure = DomainError.Validation("NOT_AWAITING_NEXT_GOAL"))
            val viewModel = viewModel(repository)
            advanceUntilIdle()

            assertEquals(NextGoalError.NOT_AWAITING, viewModel.state.value.error)
            assertFalse(viewModel.state.value.canStart)
        }

    private fun viewModel(
        repository: FakeRepository,
        measurementId: Id? = null,
    ): NextGoalViewModel {
        // 중간 목표로 다시 푸는 규칙은 고른 값만 여정 목표로 바꾼다. 칸 계산은 004 규칙 테스트가 본다.
        val rules =
            object : JourneyRules by DefaultJourneyRules() {
                override fun selectJourneyGoal(
                    preview: JourneyPreview,
                    journeyGoal: Goal?,
                ): JourneyPreview = preview.copy(journeyGoal = requireNotNull(journeyGoal))
            }
        val viewModel = NextGoalViewModel(PreviewNextJourney(repository), StartNextJourney(repository), reader, measurementId, rules)
        store.put("next-goal", viewModel)
        return viewModel
    }

    private inner class FakeRepository(
        private val previewFailure: DomainError? = null,
        // 조절기 미리보기(T192): 후보 하나 6.2km와 4.3~6.2km 직접 입력 범위.
        private val stepRange: Boolean = false,
    ) : NextJourneyRepository {
        val previews = mutableListOf<NextGoalInput>()
        val starts = mutableListOf<Pair<NextGoalInput, Goal?>>()

        override suspend fun defaultNextGoal(): DomainResult<NextGoalInput> = DomainResult.Success(defaultInput)

        override suspend fun previewNextJourney(input: NextGoalInput): DomainResult<JourneyPreview> {
            previews += input
            previewFailure?.let { return DomainResult.Failure(it) }
            return DomainResult.Success(preview(input))
        }

        override suspend fun startNextJourney(
            input: NextGoalInput,
            journeyGoal: Goal?,
        ): DomainResult<Unit> {
            starts += input to journeyGoal
            return DomainResult.Success(Unit)
        }

        private fun preview(input: NextGoalInput): JourneyPreview {
            val extend = { meters: Double -> Goal(Axis.DURATION, durationMs = fixed, distanceMeters = meters) }
            val options = (if (stepRange) listOf(6_200.0) else listOf(4_500.0, 4_800.0, 5_000.0)).map(extend)
            return JourneyPreview(
                kind = JourneyKind.EXTEND,
                axis = Axis.DURATION,
                fixedDurationMs = input.fixedGoal.durationMs,
                targetDistanceMeters = null,
                finalTarget = input.finalTarget,
                firstStageGoal = Goal(Axis.DURATION, durationMs = fixed, distanceMeters = 4_030.0),
                firstPaceRange = PaceRange(430.0, 460.0),
                journeyGoal = options.last(),
                maxStageNumber = 30,
                startVdot = null,
                firstGap = 0.0,
                holdReason = null,
                reachableGoal = options.last(),
                intermediateOptions = options,
                defaultIntermediate = options.last(),
                recommendedFinalTarget = null,
                ruleVersion = "stage-2.0.0",
                goalInputRange = if (stepRange) JourneyGoalRange(extend(4_300.0), extend(6_200.0), JourneyGoalUnit.TENTH_KM) else null,
            )
        }
    }
}
