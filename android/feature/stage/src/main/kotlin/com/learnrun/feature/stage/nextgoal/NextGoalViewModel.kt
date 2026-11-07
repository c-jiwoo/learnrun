package com.learnrun.feature.stage.nextgoal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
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
 * 다음 목표 정하기(004 FR-039·FR-040). 지금 고정값·최종 목표를 기본값으로 채우고, 고칠 때마다 1단계·여정 목표·단계 수를 다시 미리 본다.
 * 30단계로 못 닿으면 중간 목표 후보 가운데 가장 큰 값을 기본으로 고르고, "시작"은 화면에 보인 미리보기로 [StartNextJourney]를 부른다.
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
                    mutableState.update { it.copy(longBreak = awaiting?.longBreak == true) }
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
                        it.copy(axis = input.axis, fixedText = fixedText(input.fixedGoal), finalText = finalText(input.finalTarget))
                    }
                    refreshPreview(debounce = false)
                }

                is DomainResult.Failure -> {
                    mutableState.update { it.copy(loading = false, error = errorOf(result.error)) }
                }
            }
        }
    }

    /** 시간 고정·거리 고정을 바꾸면 두 입력 칸을 비우고 새로 받는다. */
    fun onAxisChange(axis: Axis) {
        if (axis == mutableState.value.axis) return
        mutableState.update { it.copy(axis = axis, fixedText = "", finalText = "") }
        refreshPreview()
    }

    fun onFixedChange(text: String) {
        mutableState.update { it.copy(fixedText = text) }
        refreshPreview()
    }

    fun onFinalChange(text: String) {
        mutableState.update { it.copy(finalText = text) }
        refreshPreview()
    }

    fun onSelectIntermediate(index: Int) {
        mutableState.update { state ->
            val preview = state.preview ?: return@update state
            state.copy(selectedIntermediate = index, shownPreview = withIntermediate(preview, index))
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
        val parsed = parseNextGoal(current.axis, current.fixedText, current.finalText)
        if (parsed is ParsedNextGoal.Invalid) {
            mutableState.update {
                it.copy(loading = false, inputError = parsed.error, preview = null, shownPreview = null, selectedIntermediate = null)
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
                        val selected = preview.defaultIntermediate?.let { preview.intermediateOptions.indexOf(it) }?.takeIf { it >= 0 }
                        mutableState.update {
                            it.copy(
                                loading = false,
                                error = null,
                                preview = preview,
                                shownPreview = preview,
                                selectedIntermediate = selected,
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
                            )
                        }
                    }
                }
            }
    }

    /** 고른 중간 목표로 칸을 다시 푼 미리보기. 004 규칙이 받지 않으면 기본 미리보기를 그대로 둔다. */
    private fun withIntermediate(
        preview: JourneyPreview,
        index: Int,
    ): JourneyPreview {
        val goal = preview.intermediateOptions.getOrNull(index) ?: return preview
        return try {
            rules.selectJourneyGoal(preview, goal)
        } catch (_: JourneyValidationException) {
            preview
        }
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
