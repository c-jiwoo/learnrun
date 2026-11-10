package com.learnrun.app.debug

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.domain.assessment.LadderRecommender
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyBasis
import com.learnrun.core.domain.stage.JourneyGoalSteps
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.JourneyValidationException
import com.learnrun.core.domain.stage.NextGoalInput
import com.learnrun.core.domain.stage.NextJourneyRepository
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.JourneySummary
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.RecommendSample
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.core.fixtures.prerun.FakeTodayRunPlanReader
import com.learnrun.feature.assessment.recommend.JourneyGoalInputError
import com.learnrun.feature.assessment.recommend.LadderRecommendScreen
import com.learnrun.feature.assessment.recommend.LadderRecommendUiState
import com.learnrun.feature.stage.nextgoal.NextGoalScreen
import com.learnrun.feature.stage.nextgoal.NextGoalViewModel
import com.learnrun.feature.stage.nextgoal.finalTargetUnreachable
import com.learnrun.feature.stage.nextgoal.parseDirectGoal
import com.learnrun.feature.stage.usecase.PreviewNextJourney
import com.learnrun.feature.stage.usecase.StartNextJourney
import com.learnrun.prototype.PrototypeState
import java.util.UUID

// 002 목표 하나로 합치기(T185). 측정 결과 첫 여정·다음 목표 정하기·설정 닿는 목표 고르기를 실제 004 규칙(DefaultJourneyRules)으로
// 푼 미리보기로 띄운다. 후보·직접 입력 범위·닿지 않음 경고가 앱과 같은 값이 된다.

internal val debugJourneyRules: JourneyRules = DefaultJourneyRules()

/** 최종 목표 칸에 넣을 값. */
internal enum class FinalGoalCase {
    EMPTY,
    REACHABLE,
    UNREACHABLE,
}

/** 표본 측정의 유효 측정 결과. id는 표본 이름으로 고정한다. */
internal fun journeyMeasurement(sample: RecommendSample): MeasurementResult =
    AssessmentFixtures.measurement(
        sample = sample,
        owner = OnboardingFixtures.USER_ID,
        id = debugId("measurement-${sample.name}"),
        runId = debugId("run-${sample.name}"),
        measuredAt = OnboardingFixtures.STARTED_AT,
    )

/**
 * 최종 목표를 비운 [empty] 미리보기로 [case]에 맞는 최종 목표를 만든다. 늘리기·줄이기만 값이 있다.
 * 닿음은 1단계와 닿는 가장 어려운 값([JourneyPreview.reachableGoal]) 사이 가운데, 못 닿음은 닿는 값보다 기록 5분·거리 2km 어려운 값이다.
 * 기록은 정분, 거리는 0.1km로 맞춘다.
 */
internal fun finalGoalFor(
    empty: JourneyPreview,
    case: FinalGoalCase,
): Goal? {
    if (case == FinalGoalCase.EMPTY || empty.kind == JourneyKind.HOLD) return null
    val fixed = empty.fixedGoal
    val first = empty.firstStageGoal
    val reachable = empty.reachableGoal ?: return null
    return when (empty.kind) {
        JourneyKind.REDUCE -> {
            val firstMs = first.targetTimeMs ?: return null
            val reachableMs = reachable.targetTimeMs ?: return null
            val ms =
                if (case ==
                    FinalGoalCase.REACHABLE
                ) {
                    ceilToMinute((firstMs + reachableMs) / 2)
                } else {
                    floorToMinute(reachableMs - 5 * MINUTE_MS)
                }
            fixed.copy(targetTimeMs = ms)
        }

        JourneyKind.EXTEND -> {
            val firstMeters = first.distanceMeters ?: return null
            val reachableMeters = reachable.distanceMeters ?: return null
            val meters = if (case == FinalGoalCase.REACHABLE) (firstMeters + reachableMeters) / 2 else reachableMeters + 2_000.0
            fixed.copy(distanceMeters = floorToTenthKm(meters))
        }

        JourneyKind.HOLD -> {
            null
        }
    }
}

/** 첫 여정 미리보기. [sample]의 고정값에 [case]대로 최종 목표를 붙여 실제 규칙으로 푼다. */
private fun firstJourneyPreview(
    sample: RecommendSample,
    case: FinalGoalCase,
): Pair<MeasurementResult, JourneyPreview> {
    val measurement = journeyMeasurement(sample)
    val target = { goal: Goal? -> ProfileStageTarget(sample.axis, goal, null) }
    val empty = debugJourneyRules.firstJourney(measurement, target(sample.goal))
    val final = finalGoalFor(empty, case) ?: return measurement to empty
    return measurement to debugJourneyRules.firstJourney(measurement, target(final))
}

/**
 * 측정 결과 첫 여정 화면(T179). 실제 규칙 미리보기에 003 이유 한 줄을 붙여 LadderRecommendViewModel과 같은 모양으로 띄운다.
 * 후보 고르기·직접 입력은 화면 안에서 바뀌고, 직접 입력은 004 규칙(selectJourneyGoal)으로 범위를 검사한다.
 */
internal fun journeyRecommend(
    name: String,
    sample: RecommendSample,
    case: FinalGoalCase,
): PrototypeState =
    screenState(name) { modifier ->
        val (measurement, preview) = remember { firstJourneyPreview(sample, case) }
        var state by remember {
            val recommendation = LadderRecommender.wrap(preview, measurement)
            val options = recommendation.intermediateOptions
            val range = recommendation.goalInputRange?.takeIf { options.isNotEmpty() }
            // 늘리기·줄이기는 +/− 조절기(T192). 시작 값은 조절기 시작 값이다.
            val steps =
                JourneyGoalSteps
                    .of(recommendation.kind, recommendation.defaultIntermediate, range, recommendation.finalTarget)
                    .takeIf { options.isNotEmpty() }
            mutableStateOf(
                LadderRecommendUiState.Ready(
                    kind = recommendation.kind,
                    firstGoal = recommendation.firstGoal,
                    reason = recommendation.reason,
                    pace = recommendation.pace,
                    intermediateOptions = options,
                    selectedIntermediate = steps?.start ?: recommendation.defaultIntermediate,
                    finalGoal = recommendation.finalTarget ?: recommendation.fixedValue,
                    reassessment = false,
                    applyAxis = sample.axis,
                    applyGoal = preview.finalTarget ?: preview.fixedGoal,
                    choosing = false,
                    goalInputRange = range,
                    unreachableNotice = finalTargetUnreachable(preview),
                    goalSteps = steps,
                ),
            )
        }
        LadderRecommendScreen(
            state = state,
            onStart = {},
            modifier = modifier,
            onSelectIntermediate = { goal ->
                state = state.copy(selectedIntermediate = goal, directInput = "", directInputError = null)
            },
            onDirectInputChange = { text -> state = state.withDirectInput(preview, text) },
            onStepGoal = { goal -> state = state.copy(selectedIntermediate = goal) },
        )
    }

private fun LadderRecommendUiState.Ready.withDirectInput(
    preview: JourneyPreview,
    text: String,
): LadderRecommendUiState.Ready {
    val range = goalInputRange ?: return this
    if (text.isBlank()) return copy(directInput = text, directInputError = null, selectedIntermediate = preview.defaultIntermediate)
    val goal =
        parseDirectGoal(range, text)
            ?: return copy(directInput = text, directInputError = JourneyGoalInputError.NOT_A_NUMBER, selectedIntermediate = null)
    return try {
        debugJourneyRules.selectJourneyGoal(preview, goal)
        copy(directInput = text, directInputError = null, selectedIntermediate = goal)
    } catch (_: JourneyValidationException) {
        copy(directInput = text, directInputError = JourneyGoalInputError.OUT_OF_RANGE, selectedIntermediate = null)
    }
}

/**
 * 다음 목표 정하기(T180). [finished] 여정의 마지막 단계를 [cleared] 기록(같은 고정값)으로 깨고 다음 목표를 기다리는 모습이다.
 * 실제 NextGoalViewModel에 가짜 저장소를 붙인다. 저장소 미리보기는 깬 기록을 근거로 004 규칙의 같은 고정값 환산
 * (`goalChangeJourney(hasDoneFixedValue = true)`, nextJourney와 같은 계산)을 쓴다. 입력·후보·직접 입력은 화면에서 그대로 움직이고 "시작"은 아무것도 하지 않는다.
 * [case]가 비움이 아니면 사용자가 최종 목표 칸에 넣은 값처럼 처음부터 채운다.
 */
internal fun nextGoal(
    name: String,
    finished: JourneyKind,
    cleared: RecommendSample,
    case: FinalGoalCase,
): PrototypeState =
    screenState(name) { modifier ->
        val viewModel =
            rememberScreenViewModel {
                val basis = journeyMeasurement(cleared)
                val fixed = requireNotNull(cleared.goal)
                val empty = NextGoalInput(cleared.axis, fixed)
                val final = finalGoalFor(clearedPreview(basis, empty), case)
                val repository = DebugNextJourneyRepository(basis, empty.copy(finalTarget = final))
                NextGoalViewModel(
                    previewNextJourney = PreviewNextJourney(repository),
                    startNextJourney = StartNextJourney(repository),
                    reader = FakeTodayRunPlanReader(awaitingNextGoalPlan(finished, cleared)),
                    rules = debugJourneyRules,
                )
            }
        val state by viewModel.state.collectAsStateWithLifecycle()
        NextGoalScreen(
            state = state,
            onBack = {},
            onReassess = {},
            onAxisChange = viewModel::onAxisChange,
            onFixedChange = viewModel::onFixedChange,
            onSelectIntermediate = viewModel::onSelectIntermediate,
            onStart = {},
            onRetry = viewModel::load,
            onDirectGoalChange = viewModel::onDirectGoalChange,
            onStepGoal = viewModel::onStepGoal,
            modifier = modifier,
        )
    }

private fun clearedPreview(
    basis: MeasurementResult,
    input: NextGoalInput,
): JourneyPreview = debugJourneyRules.goalChangeJourney(JourneyBasis.Measurement(basis), hasDoneFixedValue = true, target = input.target())

/** 깬 기록 하나로 다음 여정을 미리 보는 가짜 저장소. 시작은 늘 성공한다. */
private class DebugNextJourneyRepository(
    private val basis: MeasurementResult,
    private val default: NextGoalInput,
) : NextJourneyRepository {
    override suspend fun defaultNextGoal(): DomainResult<NextGoalInput> = DomainResult.Success(default)

    override suspend fun previewNextJourney(input: NextGoalInput): DomainResult<JourneyPreview> =
        try {
            DomainResult.Success(clearedPreview(basis, input))
        } catch (cause: JourneyValidationException) {
            DomainResult.Failure(cause.error)
        }

    override suspend fun startNextJourney(
        input: NextGoalInput,
        journeyGoal: Goal?,
    ): DomainResult<Unit> = DomainResult.Success(Unit)
}

/** 30단계 마지막 단계를 깨고 다음 목표를 기다리는 계획. 화면은 여정 종류와 대기 여부만 읽는다. */
private fun awaitingNextGoalPlan(
    finished: JourneyKind,
    cleared: RecommendSample,
): TodayRunPlan {
    val fixed = requireNotNull(cleared.goal)
    val journeyGoal =
        if (cleared.axis ==
            Axis.DURATION
        ) {
            fixed.copy(distanceMeters = cleared.distanceMeters)
        } else {
            fixed.copy(targetTimeMs = cleared.sustainedMs)
        }
    return TodayRunPlan(
        version = 1L,
        readiness = StageReadiness.READY,
        axis = cleared.axis,
        currentStageNumber = LAST_STAGE,
        ladderId = debugId("ladder-${cleared.name}"),
        journey =
            JourneySummary(
                journeyId = debugId("journey-${cleared.name}"),
                journeyIndex = 1,
                kind = finished,
                fixedGoal = fixed,
                journeyGoal = journeyGoal,
                intermediateGoal = false,
                stageCount = LAST_STAGE,
            ),
        challenge = ChallengeAvailability.AwaitingNextGoal(longBreak = false),
    )
}

/** 줄이기 여정 끝: 10km를 55분에 달렸다. */
internal val CLEARED_REDUCE_10KM: RecommendSample =
    AssessmentFixtures.JOURNEY_REDUCE_10KM.copy(
        name = "CLEARED_REDUCE_10KM",
        sustainedMs = 55 * MINUTE_MS,
        distanceMeters = 10_000.0,
        paceSecPerKm = 330.0,
    )

/** 늘리기 여정 끝: 30분 동안 5km를 달렸다. */
internal val CLEARED_EXTEND_30MIN: RecommendSample =
    AssessmentFixtures.JOURNEY_EXTEND_30MIN.copy(
        name = "CLEARED_EXTEND_30MIN",
        sustainedMs = 30 * MINUTE_MS,
        distanceMeters = 5_000.0,
        paceSecPerKm = 360.0,
    )

internal fun debugId(seed: String) = Id(UUID.nameUUIDFromBytes("debug-$seed".toByteArray()))

private fun ceilToMinute(ms: Long) = (ms + MINUTE_MS - 1) / MINUTE_MS * MINUTE_MS

private fun floorToMinute(ms: Long) = ms / MINUTE_MS * MINUTE_MS

private fun floorToTenthKm(meters: Double) = kotlin.math.floor(meters / TENTH_KM) * TENTH_KM

private const val MINUTE_MS = 60_000L
private const val TENTH_KM = 100.0
private const val LAST_STAGE = 30
