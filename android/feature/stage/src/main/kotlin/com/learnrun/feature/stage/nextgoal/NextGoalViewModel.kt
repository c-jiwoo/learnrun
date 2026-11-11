package com.learnrun.feature.stage.nextgoal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.JourneyValidationException
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.feature.stage.usecase.PreviewNextJourney
import com.learnrun.feature.stage.usecase.StartNextJourney
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 다음 목표 정하기(004 FR-039·FR-040). 지금 고정값을 기본값으로 채우고, 고칠 때마다 1단계·여정 목표·단계 수를 다시 미리 본다.
 * 최종 목표 입력 칸은 없고(T189), 버티기를 끝냈으면 프로필 최종 목표를 그대로 넘겨 후보(닿으면 그 값, 아니면 가장 어려운 값)를 정한다.
 * 여정 목표 후보(늘리기·줄이기는 하나, 버티기는 30단계로 못 닿을 때 이정표 여럿)의 기본값을 골라 두고, 범위 안 직접 입력도 받는다(FR-010).
 * 늘리기·줄이기는 고른 여정 목표가 곧 최종 목표라 그 값으로 다시 푼 미리보기를 보여 주고(목표 하나로 합치기, 2026-11-09),
 * "시작"은 화면에 보인 미리보기로 [StartNextJourney]를 부른다. 저장소가 같은 트랜잭션에서 그 목표를 002 프로필 최종 목표로 저장한다.
 * [measurementId]는 긴 휴식 뒤 003 실력 재기로 다시 잰 측정이다. 있으면 그 측정으로 1단계를 정한다(× 0.9).
 * 긴 휴식 여부는 계획의 [ChallengeAvailability.AwaitingNextGoal.longBreak]로 본다.
 */
class NextGoalViewModel(
    private val previewNextJourney: PreviewNextJourney,
    private val startNextJourney: StartNextJourney,
    private val reader: TodayRunPlanReader,
    private val measurementId: Id? = null,
    private val rules: JourneyRules = DefaultJourneyRules(),
) : ViewModel() {
    private val mutableState = MutableStateFlow(NextGoalUiState(remeasured = measurementId != null))
    val state: StateFlow<NextGoalUiState> = mutableState.asStateFlow()

    private var previewJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                reader.observe().collect { plan ->
                    val awaiting = plan.challenge as? ChallengeAvailability.AwaitingNextGoal
                    mutableState.update {
                        it.copy(
                            longBreak = awaiting?.longBreak == true,
                            // 새 여정을 시작한 뒤 바뀐 여정 종류로 제목이 흔들리지 않게 대기 중일 때만 읽는다.
                            finishedKind = if (awaiting != null) plan.journey?.kind else it.finishedKind,
                        )
                    }
                }
            } catch (cause: CancellationException) {
                throw cause
            } catch (_: Exception) {
                // 긴 휴식 안내만 못 보일 뿐 다음 목표 정하기는 계속할 수 있다.
            }
        }
        load()
    }

    /** 기본값을 다시 읽는다. 조회 실패 뒤 "다시 시도"에도 쓴다. */
    fun load() {
        viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            when (val result = previewNextJourney.defaultInput()) {
                is DomainResult.Success -> {
                    val input = result.value
                    mutableState.update {
                        it.copy(axis = input.axis, fixedText = fixedText(input.fixedGoal), defaultInput = input)
                    }
                    refreshPreview(debounce = false)
                }

                is DomainResult.Failure -> {
                    mutableState.update { it.copy(loading = false, error = errorOf(result.error)) }
                }
            }
        }
    }

    /** 시간 고정·거리 고정을 바꾸면 고정값 칸을 비우고 새로 받는다. */
    fun onAxisChange(axis: Axis) {
        if (axis == mutableState.value.axis) return
        mutableState.update { it.copy(axis = axis, fixedText = "") }
        refreshPreview()
    }

    fun onFixedChange(text: String) {
        mutableState.update { it.copy(fixedText = text) }
        refreshPreview()
    }

    /** 후보를 누르면 직접 입력을 비우고 그 후보로 다시 푼다. */
    fun onSelectIntermediate(index: Int) {
        mutableState.update { state ->
            val preview = state.preview ?: return@update state
            val goal = preview.intermediateOptions.getOrNull(index) ?: return@update state
            state.copy(
                selectedIntermediate = index,
                shownPreview = select(preview, goal) ?: preview,
                directText = "",
                directError = null,
            )
        }
    }

    /** +/− 조절기로 여정 목표를 고른다(T192). 조절기 값이 아니거나 004 규칙이 받지 않으면 그대로다. */
    fun onStepGoal(goal: Goal) {
        mutableState.update { state ->
            val preview = state.preview ?: return@update state
            val steps = goalSteps(preview) ?: return@update state
            if (steps.indexOf(goal) < 0) return@update state
            val chosen = select(preview, goal) ?: return@update state
            state.copy(
                selectedIntermediate = preview.intermediateOptions.indexOf(goal),
                shownPreview = chosen,
                directText = "",
                directError = null,
            )
        }
    }

    /**
     * 여정 목표 직접 입력(FR-010). 범위 안이고 단위에 맞으면 후보 선택을 풀고(-1) 그 값으로 다시 푼다.
     * 숫자가 아니거나 범위 밖이면 칸 아래에 오류를 두고 "시작"을 막는다. 비우면 기본 후보로 돌아간다.
     */
    fun onDirectGoalChange(text: String) {
        mutableState.update { state ->
            val preview = state.preview ?: return@update state.copy(directText = text)
            val range = preview.goalInputRange ?: return@update state.copy(directText = text)
            if (text.isBlank()) {
                return@update state.copy(
                    directText = "",
                    directError = null,
                    selectedIntermediate = defaultIndex(preview),
                    shownPreview = defaultShown(preview),
                )
            }
            val goal = parseDirectGoal(range, text)
            val chosen = goal?.let { select(preview, it) }
            when {
                goal == null -> {
                    state.copy(
                        directText = text,
                        directError = NextGoalDirectError.INVALID,
                        selectedIntermediate = -1,
                        shownPreview = defaultShown(preview),
                    )
                }

                chosen == null -> {
                    state.copy(
                        directText = text,
                        directError = NextGoalDirectError.OUT_OF_RANGE,
                        selectedIntermediate = -1,
                        shownPreview = defaultShown(preview),
                    )
                }

                else -> {
                    state.copy(directText = text, directError = null, selectedIntermediate = -1, shownPreview = chosen)
                }
            }
        }
    }

    fun onStart() {
        val shown = mutableState.value.shownPreview ?: return
        if (!mutableState.value.canStart) return
        mutableState.update { it.copy(starting = true) }
        viewModelScope.launch {
            when (val result = startNextJourney(shown, measurementId)) {
                is DomainResult.Success -> mutableState.update { it.copy(starting = false, started = true) }
                is DomainResult.Failure -> mutableState.update { it.copy(starting = false, error = errorOf(result.error)) }
            }
        }
    }

    private fun refreshPreview(debounce: Boolean = true) {
        previewJob?.cancel()
        val current = mutableState.value
        val parsed = parseNextGoal(current.axis, current.fixedText, current.defaultInput?.finalTarget)
        if (parsed is ParsedNextGoal.Invalid) {
            mutableState.update {
                it.copy(
                    loading = false,
                    inputError = parsed.error,
                    preview = null,
                    shownPreview = null,
                    selectedIntermediate = null,
                    directText = "",
                    directError = null,
                )
            }
            return
        }
        val input = (parsed as ParsedNextGoal.Valid).input.copy(measurementId = measurementId)
        mutableState.update { it.copy(inputError = null) }
        previewJob =
            viewModelScope.launch {
                if (debounce) delay(PREVIEW_DEBOUNCE_MS)
                when (val result = previewNextJourney(input)) {
                    is DomainResult.Success -> {
                        val preview = result.value
                        // 고정값이 바뀌면 범위도 바뀌므로 직접 입력은 비우고 기본 후보로 돌아간다.
                        mutableState.update {
                            it.copy(
                                loading = false,
                                error = null,
                                preview = preview,
                                shownPreview = defaultShown(preview),
                                selectedIntermediate = defaultIndex(preview),
                                directText = "",
                                directError = null,
                            )
                        }
                    }

                    is DomainResult.Failure -> {
                        mutableState.update {
                            it.copy(
                                loading = false,
                                error = errorOf(result.error),
                                preview = null,
                                shownPreview = null,
                                selectedIntermediate = null,
                                directText = "",
                                directError = null,
                            )
                        }
                    }
                }
            }
    }

    private fun defaultIndex(preview: JourneyPreview): Int? =
        preview.defaultIntermediate?.let { preview.intermediateOptions.indexOf(it) }?.takeIf { it >= 0 }

    /**
     * 기본 후보로 푼 미리보기. 늘리기·줄이기는 후보가 곧 최종 목표라 그 값으로 다시 풀어 "시작"이 프로필 최종 목표도 같이 넘기게 한다.
     * 버티기는 저장소가 이미 기본 이정표로 푼 값이다.
     */
    private fun defaultShown(preview: JourneyPreview): JourneyPreview {
        // 조절기가 있으면 조절기 시작 값(거리는 0.5km 단위로 내린 값)으로 푼다(T192).
        val goal = goalSteps(preview)?.start ?: preview.defaultIntermediate
        if (preview.kind == JourneyKind.HOLD || goal == null) return preview
        return select(preview, goal) ?: preview
    }

    /** 고른 여정 목표로 칸을 다시 푼 미리보기. 004 규칙이 받지 않으면(범위 밖·단위 안 맞음) null이다. */
    private fun select(
        preview: JourneyPreview,
        goal: Goal,
    ): JourneyPreview? =
        try {
            rules.selectJourneyGoal(preview, goal)
        } catch (_: JourneyValidationException) {
            null
        }

    private fun errorOf(error: DomainError): NextGoalError =
        when {
            error is DomainError.Validation && error.code == NOT_AWAITING_NEXT_GOAL -> NextGoalError.NOT_AWAITING
            error is DomainError.Validation && error.code in RANGE_CODES -> NextGoalError.OUT_OF_RANGE
            else -> NextGoalError.FAILED
        }

    private companion object {
        const val PREVIEW_DEBOUNCE_MS = 300L
        const val NOT_AWAITING_NEXT_GOAL = "NOT_AWAITING_NEXT_GOAL"
        val RANGE_CODES = setOf(ValidationCodes.OUT_OF_RANGE, ValidationCodes.NOT_ALLOWED, ValidationCodes.INVALID_FORMAT)
    }
}
