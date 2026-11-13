package com.learnrun.feature.assessment.result

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.InvalidStreakAdvisor
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.MeasurementType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 결과 화면에서 저장이 안 된 이유. */
enum class ResultProblem {
    // 004 사다리 규칙이 아직 없어 추천을 만들 수 없다.
    RULES_UNAVAILABLE,
    GOAL_UNAVAILABLE,

    // 지금 측정값과 목표로는 첫 여정을 만들 수 없다. 다시 재게 한다.
    JOURNEY_UNAVAILABLE,
    SAVE_FAILED,
}

/**
 * 측정 결과·체감 강도 화면(US2 AS1, FR-011, research R11). 유효 측정은 체감 강도를 고를 때 저장하고 제안 화면으로 보낸다.
 * 앱을 다시 열어 들어오면 run으로 측정값을 다시 계산하므로 체감 강도 입력부터 이어 간다.
 */
class AssessmentResultViewModel(
    private val repository: AssessmentRepository,
    private val runId: RunId,
) : ViewModel() {
    private val mutableState = MutableStateFlow<AssessmentResultUiState>(AssessmentResultUiState.Loading)
    val state: StateFlow<AssessmentResultUiState> = mutableState.asStateFlow()

    // 체감 강도까지 저장해 만든 제안. 화면이 제안 화면으로 넘어간다.
    private val mutableProposal = MutableStateFlow<Id?>(null)
    val proposal: StateFlow<Id?> = mutableProposal.asStateFlow()

    // 재측정을 제안 없이 저장했고 수준을 낼 여정이 없다. 스테이지 홈으로 돌아간다.
    private val mutableFinished = MutableStateFlow(false)
    val finished: StateFlow<Boolean> = mutableFinished.asStateFlow()

    // 재측정이 지금 여정 1단계 이상이다. 수준 안내 화면(`assessment/level/{runId}`)으로 간다(T127).
    private val mutableLevel = MutableStateFlow(false)
    val level: StateFlow<Boolean> = mutableLevel.asStateFlow()

    // 004 다음 목표 대기 중 재측정이다. 004 다음 목표 정하기로 이 측정을 넘긴다(T115).
    private val mutableNextGoal = MutableStateFlow<Id?>(null)
    val nextGoal: StateFlow<Id?> = mutableNextGoal.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    fun onExertionSelected(level: Int) {
        mutableState.update {
            (it as? AssessmentResultUiState.Valid)?.copy(
                selectedExertion = level,
                // 같은 측정값으로는 결과가 바뀌지 않는 문제는 체감 강도를 다시 골라도 남긴다.
                problem = it.problem.takeIf { problem -> problem in STICKY_PROBLEMS },
            ) ?: it
        }
    }

    fun onNext() {
        val current = mutableState.value as? AssessmentResultUiState.Valid ?: return
        val exertion = current.selectedExertion ?: return
        if (current.saving || current.problem in STICKY_PROBLEMS) return
        mutableState.value = current.copy(saving = true, problem = null)
        viewModelScope.launch {
            when (val saved = repository.saveValid(runId, exertion)) {
                is DomainResult.Success -> {
                    mutableState.value = current.copy(saving = false)
                    val proposal = saved.value
                    if (proposal != null) {
                        mutableProposal.value = proposal.id
                    } else {
                        when (val outcome = repository.observeReassessmentOutcome(runId).first()) {
                            is ReassessmentOutcome.Level -> mutableLevel.value = true
                            is ReassessmentOutcome.AwaitingNextGoal -> mutableNextGoal.value = outcome.measurementId
                            else -> mutableFinished.value = true
                        }
                    }
                }

                is DomainResult.Failure -> {
                    val problem =
                        when (saved.error) {
                            is DomainError.Unavailable -> ResultProblem.RULES_UNAVAILABLE
                            DomainError.Validation(ValidationCodes.NOT_ALLOWED, "axis") -> ResultProblem.GOAL_UNAVAILABLE
                            DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "journeyGoal") -> ResultProblem.JOURNEY_UNAVAILABLE
                            else -> ResultProblem.SAVE_FAILED
                        }
                    mutableState.value = current.copy(saving = false, problem = problem)
                }
            }
        }
    }

    /** 무효 결과 저장만 다시 시도한다. 새 측정으로 이동해 미저장 결과를 숨기지 않는다. */
    fun retryInvalidSave() {
        val current = mutableState.value as? AssessmentResultUiState.Invalid ?: return
        if (!current.saveFailed) return
        mutableState.value = AssessmentResultUiState.Loading
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val outcome =
            when (val evaluated = repository.evaluate(runId)) {
                is DomainResult.Success -> evaluated.value
                is DomainResult.Failure -> return run { mutableState.value = AssessmentResultUiState.Missing }
            }
        val computation = outcome.computation
        if (!computation.valid) {
            // 무효 측정은 체감 강도 없이 종료 즉시 저장한다(research R11). 이미 저장했으면 그 값을 쓴다.
            if (outcome.saved == null && repository.saveInvalid(runId) is DomainResult.Failure) {
                mutableState.value =
                    AssessmentResultUiState.Invalid(
                        reason = computation.invalidReason,
                        advice = InvalidStreakAdvisor.single(computation.invalidReason),
                        firstMeasurement = outcome.type == MeasurementType.FIRST,
                        saveFailed = true,
                        sustainedMs = computation.sustainedMs,
                        distanceMeters = computation.distanceMeters,
                    )
                return
            }
            val advice =
                InvalidStreakAdvisor.advise(repository.observeHistory().first()) ?: InvalidStreakAdvisor.single(computation.invalidReason)
            mutableState.value =
                AssessmentResultUiState.Invalid(
                    reason = computation.invalidReason,
                    advice = advice,
                    firstMeasurement = outcome.type == MeasurementType.FIRST,
                    sustainedMs = computation.sustainedMs,
                    distanceMeters = computation.distanceMeters,
                )
            return
        }
        mutableState.value =
            AssessmentResultUiState.Valid(
                sustainedMs = computation.sustainedMs,
                distanceMeters = computation.distanceMeters,
                comfortablePaceSecPerKm = computation.comfortablePaceSecPerKm,
                selectedExertion = outcome.saved?.perceivedExertion,
                saving = false,
                firstMeasurement = outcome.type == MeasurementType.FIRST,
            )
    }
}

private val STICKY_PROBLEMS = setOf(ResultProblem.GOAL_UNAVAILABLE, ResultProblem.JOURNEY_UNAVAILABLE)
