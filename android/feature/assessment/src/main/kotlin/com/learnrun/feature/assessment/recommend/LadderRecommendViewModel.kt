package com.learnrun.feature.assessment.recommend

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.LadderProposal
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.JourneyGoalRange
import com.learnrun.core.domain.stage.JourneyGoalSteps
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface LadderRecommendUiState {
    data object Loading : LadderRecommendUiState

    // 추천 기록이 없거나 이미 답한·취소된 제안이다.
    data object Unavailable : LadderRecommendUiState

    /**
     * 여정 종류·1단계 목표·이유·목표 페이스 범위(FR-013)와 "시작" 하나(FR-015).
     * [intermediateOptions]가 있으면 여정 목표를 고르고, 기본은 가장 어려운 값이다(FR-024). 늘리기·줄이기는 늘 후보 하나다(2026-11-09).
     * [goalInputRange]가 있으면 후보 대신 범위 안 값을 [directInput]으로 넣을 수 있다. 유효한 값이면 [selectedIntermediate]가 그 값이고,
     * 범위 밖이면 [directInputError]가 있고 [selectedIntermediate]는 null이라 "시작"을 막는다.
     * [unreachableNotice]는 늘리기·줄이기에서 넣은 최종 목표가 이번 여정에서 닿지 않아 후보와 다를 때다.
     * [easierNotice]는 넣은 최종 목표가 1단계보다 어렵지 않아 닿을 수 있는 후보로 바꿨을 때다(S15P31E104-614). 두 안내는 함께 켜지지 않는다.
     * [reassessment]면 새 여정 제안이고 [applyAxis]·[applyGoal]을 함께 보여 준다(FR-019).
     */
    data class Ready(
        val kind: JourneyKind?,
        val firstGoal: Goal,
        val reason: String,
        val pace: PaceRange,
        val intermediateOptions: List<Goal>,
        val selectedIntermediate: Goal?,
        // 중간 목표를 고를 때 보여 주는 최종 목표(범위로 자른 값, 없으면 고정값).
        val finalGoal: Goal?,
        val reassessment: Boolean,
        val applyAxis: Axis,
        val applyGoal: Goal?,
        val choosing: Boolean,
        val failed: Boolean = false,
        val goalInputRange: JourneyGoalRange? = null,
        val directInput: String = "",
        val directInputError: JourneyGoalInputError? = null,
        val unreachableNotice: Boolean = false,
        val easierNotice: Boolean = false,
        // 늘리기·줄이기 여정 목표 +/− 조절기 값(004 FR-010, 2026-11-10). 있으면 후보·직접 입력 대신 이 값 중에서 고른다.
        val goalSteps: JourneyGoalSteps? = null,
    ) : LadderRecommendUiState {
        /** 직접 입력이 비었거나 유효할 때만 시작할 수 있다. */
        val canStart: Boolean
            get() = !choosing && directInputError == null
    }
}

/** 첫 여정 화면(US2 AS2·AS8~AS10). "시작"하면 [done]이 true가 되고 화면이 스테이지 홈으로 돌아간다. */
class LadderRecommendViewModel(
    private val repository: AssessmentRepository,
    private val reservationId: Id,
) : ViewModel() {
    private val mutableState = MutableStateFlow<LadderRecommendUiState>(LadderRecommendUiState.Loading)
    val state: StateFlow<LadderRecommendUiState> = mutableState.asStateFlow()

    private val mutableDone = MutableStateFlow(false)
    val done: StateFlow<Boolean> = mutableDone.asStateFlow()

    init {
        viewModelScope.launch {
            repository.observeProposal(reservationId).collect { proposal ->
                // 시작한 뒤에는 상태가 바뀌어도 화면을 바꾸지 않는다. 곧 [done]으로 떠난다.
                if (mutableDone.value) return@collect
                val previous = mutableState.value as? LadderRecommendUiState.Ready
                mutableState.value = proposal?.toUiState(previous) ?: LadderRecommendUiState.Unavailable
            }
        }
    }

    /** 여정 목표 후보 중 하나를 고른다. 직접 입력은 비운다. 후보에 없는 값은 무시한다. */
    fun onSelectIntermediate(goal: Goal) {
        mutableState.update { current ->
            if (current is LadderRecommendUiState.Ready && goal in current.intermediateOptions) {
                current.copy(selectedIntermediate = goal, directInput = "", directInputError = null)
            } else {
                current
            }
        }
    }

    /** +/− 조절기로 여정 목표를 고른다(2026-11-10). 조절기 값이 아니면 무시한다. */
    fun onStepGoal(goal: Goal) {
        mutableState.update { current ->
            val steps = (current as? LadderRecommendUiState.Ready)?.goalSteps
            if (current is LadderRecommendUiState.Ready && steps != null && !current.choosing && steps.indexOf(goal) >= 0) {
                current.copy(selectedIntermediate = goal, directInput = "", directInputError = null)
            } else {
                current
            }
        }
    }

    /**
     * 여정 목표 직접 입력(FR-024, 004 FR-010). 범위 안 값이면 그 값을 고르고 후보 선택을 푼다.
     * 비우면 기본 후보로 돌아가고, 범위 밖이거나 숫자가 아니면 오류를 보이고 "시작"을 막는다.
     */
    fun onDirectInputChange(text: String) {
        mutableState.update { current ->
            if (current is LadderRecommendUiState.Ready && current.goalInputRange != null && !current.choosing) {
                current.withDirectInput(text, fallback = current.intermediateOptions.lastOrNull())
            } else {
                current
            }
        }
    }

    /** 재측정 새 여정 제안에서 "지금 여정 계속". 제안만 닫고 스테이지는 그대로다(FR-019). */
    fun onKeepCurrent() {
        val current = mutableState.value as? LadderRecommendUiState.Ready ?: return
        if (current.choosing || !current.reassessment) return
        mutableState.value = current.copy(choosing = true, failed = false)
        viewModelScope.launch {
            when (repository.dismiss(reservationId)) {
                is DomainResult.Success -> {
                    mutableDone.value = true
                }

                is DomainResult.Failure -> {
                    mutableState.update {
                        (it as? LadderRecommendUiState.Ready)?.copy(choosing = false, failed = true)
                            ?: it
                    }
                }
            }
        }
    }

    fun onStart() {
        val current = mutableState.value as? LadderRecommendUiState.Ready ?: return
        if (!current.canStart) return
        mutableState.value = current.copy(choosing = true, failed = false)
        viewModelScope.launch {
            when (repository.start(reservationId, current.selectedIntermediate)) {
                is DomainResult.Success -> {
                    mutableDone.value = true
                }

                is DomainResult.Failure -> {
                    mutableState.update {
                        (it as? LadderRecommendUiState.Ready)?.copy(choosing = false, failed = true)
                            ?: it
                    }
                }
            }
        }
    }

    private fun LadderProposal.toUiState(previous: LadderRecommendUiState.Ready?): LadderRecommendUiState {
        if (reservation.status != LadderReservationStatus.AWAITING_SELECTION) return LadderRecommendUiState.Unavailable
        val options = recommendation?.intermediateOptions.orEmpty()
        val default = recommendation?.defaultIntermediate
        val range = recommendation?.goalInputRange?.takeIf { options.isNotEmpty() }
        val steps =
            recommendation?.takeIf { options.isNotEmpty() }?.let { JourneyGoalSteps.of(it.kind, default, range, it.finalTarget) }
        val ready =
            LadderRecommendUiState.Ready(
                kind = reservation.journeyKind,
                firstGoal = reservation.recommendedFirstGoal,
                reason = reservation.reason,
                pace = reservation.recommendedPace,
                intermediateOptions = options,
                // 다시 그려도 사용자가 고른 값을 지키고, 처음에는 가장 어려운 값을 골라 둔다.
                // 조절기가 있으면 조절기 시작 값(거리는 0.5km 단위로 내린 값)을 골라 둔다.
                selectedIntermediate =
                    previous?.selectedIntermediate?.takeIf { it in options || (steps?.indexOf(it) ?: -1) >= 0 } ?: steps?.start ?: default,
                finalGoal = recommendation?.let { it.finalTarget ?: it.fixedValue },
                reassessment = measurement.type == MeasurementType.REASSESSMENT,
                applyAxis = reservation.axis,
                applyGoal = reservation.goal,
                choosing = false,
                goalInputRange = range,
                unreachableNotice = recommendation?.let { unreachable(it.kind, it.finalTarget, default) } == true,
                easierNotice = recommendation?.let { easierThanFirst(it.kind, it.finalTarget, it.firstGoal, default) } == true,
                goalSteps = steps,
            )
        // 넣던 직접 입력은 새 범위로 다시 검사한다.
        val typed = previous?.directInput.orEmpty()
        return if (steps == null && range != null && typed.isNotBlank()) ready.withDirectInput(typed, fallback = default) else ready
    }

    private fun LadderRecommendUiState.Ready.withDirectInput(
        text: String,
        fallback: Goal?,
    ): LadderRecommendUiState.Ready {
        val range = goalInputRange ?: return this
        return when (val parsed = JourneyGoalInputParser.parse(text, range)) {
            JourneyGoalInputParser.Result.Empty -> {
                copy(directInput = text, directInputError = null, selectedIntermediate = fallback)
            }

            is JourneyGoalInputParser.Result.Valid -> {
                copy(directInput = text, directInputError = null, selectedIntermediate = parsed.goal)
            }

            is JourneyGoalInputParser.Result.Invalid -> {
                copy(directInput = text, directInputError = parsed.error, selectedIntermediate = null)
            }
        }
    }

    /**
     * 늘리기·줄이기에서 넣은 최종 목표가 후보보다 어려우면(30단계로 닿지 않아 닿을 수 있는 값으로 바꿨으면) true다.
     * 최종 목표를 비웠거나 후보가 곧 최종 목표이거나, 최종 목표가 1단계보다 쉬워 바꾼 경우는 false다.
     */
    private fun unreachable(
        kind: JourneyKind,
        finalTarget: Goal?,
        candidate: Goal?,
    ): Boolean {
        if (finalTarget == null || candidate == null) return false
        return when (kind) {
            JourneyKind.EXTEND -> {
                val target = finalTarget.distanceMeters ?: return false
                val reachable = candidate.distanceMeters ?: return false
                target > reachable
            }

            JourneyKind.REDUCE -> {
                val target = finalTarget.targetTimeMs ?: return false
                val reachable = candidate.targetTimeMs ?: return false
                target < reachable
            }

            JourneyKind.HOLD -> {
                false
            }
        }
    }

    /**
     * 늘리기·줄이기에서 넣은 최종 목표가 1단계보다 어렵지 않아 004가 닿을 수 있는 후보로 바꿨으면 true다(S15P31E104-614).
     * 늘리기는 목표 거리가 1단계 거리 이하, 줄이기는 목표 기록이 1단계 기록 이상일 때다. 후보가 넣은 값과 같으면 false다.
     */
    private fun easierThanFirst(
        kind: JourneyKind,
        finalTarget: Goal?,
        first: Goal,
        candidate: Goal?,
    ): Boolean {
        if (finalTarget == null || candidate == null) return false
        return when (kind) {
            JourneyKind.EXTEND -> {
                val target = finalTarget.distanceMeters ?: return false
                val firstDistance = first.distanceMeters ?: return false
                target <= firstDistance && candidate.distanceMeters != target
            }

            JourneyKind.REDUCE -> {
                val target = finalTarget.targetTimeMs ?: return false
                val firstRecord = first.targetTimeMs ?: return false
                target >= firstRecord && candidate.targetTimeMs != target
            }

            JourneyKind.HOLD -> {
                false
            }
        }
    }
}
