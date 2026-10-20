package com.learnrun.feature.onboarding.goal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.DefaultRecommender
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.onboarding.GoalInputValidator
import com.learnrun.core.domain.onboarding.GoalProfileMapper
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.port.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import javax.inject.Inject

/**
 * 목표 화면 입력. 텍스트 칸 값을 그대로 들고 있다가 저장할 때만 001 Goal 단위로 바꾼다.
 * [distanceKm]는 달리는 거리·기록 줄이기의 목표 거리(km), [recordMinutes]·[recordSeconds]는 기록 줄이기의 목표 기록이다.
 */
data class GoalUiState(
    val loaded: Boolean = false,
    val axis: Axis? = null,
    val recommendedAxis: Axis = Axis.DURATION,
    val durationMinutes: String = "",
    val distanceKm: String = "",
    val recordMinutes: String = "",
    val recordSeconds: String = "",
    val violations: List<GoalViolation> = emptyList(),
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
)

/**
 * 온보딩 GOAL 단계(T041, research R3·R4·R8). 아직 이 단계를 저장하지 않았으면 경험별 추천 축을 미리 고르고,
 * 저장했으면 프로필 값을 보여 준다. 체중 목표는 달리기 스테이지 연결 설계 전까지 고를 수 없다.
 */
@HiltViewModel
class GoalViewModel
    @Inject
    constructor(
        private val onboarding: OnboardingRepository,
        private val profiles: ProfileRepository,
    ) : ViewModel() {
        private val _state = MutableStateFlow(GoalUiState())
        val state: StateFlow<GoalUiState> = _state.asStateFlow()

        private val saved = Channel<OnboardingStep>(Channel.BUFFERED)
        val savedSteps: Flow<OnboardingStep> = saved.receiveAsFlow()

        init {
            viewModelScope.launch {
                val profile = profiles.observe().first()
                val progress = onboarding.observe().first()
                val recommended = DefaultRecommender.recommend(profile.experience ?: Experience.NEW).axis
                val goalSaved = progress.lastSavedStep?.let { it >= OnboardingStep.GOAL } == true
                _state.value =
                    if (goalSaved && profile.axis in RUNNING_AXES) {
                        GoalUiState(loaded = true, recommendedAxis = recommended).withProfile(profile)
                    } else {
                        GoalUiState(loaded = true, axis = recommended, recommendedAxis = recommended)
                    }
            }
        }

        fun selectAxis(axis: Axis) = edit { it.copy(axis = axis.takeIf { a -> a in RUNNING_AXES } ?: it.axis) }

        fun changeDuration(text: String) = edit { it.copy(durationMinutes = text.filter(Char::isDigit)) }

        fun changeDistance(text: String) = edit { it.copy(distanceKm = decimalText(text)) }

        fun choosePreset(meters: Double) = edit { it.copy(distanceKm = kmText(meters)) }

        fun changeRecordMinutes(text: String) = edit { it.copy(recordMinutes = text.filter(Char::isDigit)) }

        fun changeRecordSeconds(text: String) = edit { it.copy(recordSeconds = text.filter(Char::isDigit).take(2)) }

        fun submit() {
            val current = _state.value
            val axis = current.axis ?: return
            if (!current.loaded || current.saving) return
            val input = current.toGoalInput()
            val violations = GoalInputValidator.validate(axis, input, null)
            if (violations.isNotEmpty()) {
                _state.update { it.copy(violations = violations) }
                return
            }
            _state.update { it.copy(saving = true, saveFailed = false) }
            viewModelScope.launch {
                val answer = OnboardingStepInput.GoalAnswer(axis, GoalProfileMapper.toPatch(axis, input), null, current.recommendedAxis)
                val result = onboarding.saveStep(answer)
                _state.update { it.copy(saving = false, saveFailed = result is DomainResult.Failure) }
                if (result is DomainResult.Success) saved.send(OnboardingStep.GOAL)
            }
        }

        private fun edit(change: (GoalUiState) -> GoalUiState) {
            if (!_state.value.loaded) return
            _state.update { change(it).copy(violations = emptyList(), saveFailed = false) }
        }

        companion object {
            /** 목표 화면에 보이는 축. 체중 줄이기는 후속 설계 전까지 빠진다(spec US2·US4). */
            val RUNNING_AXES = listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD)
        }
    }

/** 화면 입력을 001 Goal 단위로 바꾼다. 빈 칸은 null(비워 둔 목표)이다. */
internal fun GoalUiState.toGoalInput(): GoalInput {
    val minutes = durationMinutes.toLongOrNull()
    val meters = distanceKm.toBigDecimalOrNull()?.movePointRight(3)?.toDouble()
    val recordMs =
        if (recordMinutes.isBlank() && recordSeconds.isBlank()) {
            null
        } else {
            ((recordMinutes.toLongOrNull() ?: 0) * 60 + (recordSeconds.toLongOrNull() ?: 0)) * 1_000
        }
    return when (axis) {
        Axis.DURATION -> GoalInput(durationMs = minutes?.times(60_000))
        Axis.DISTANCE -> GoalInput(distanceMeters = meters)
        Axis.RECORD -> GoalInput(distanceMeters = meters, targetTimeMs = recordMs)
        Axis.WEIGHT, null -> GoalInput()
    }
}

private fun GoalUiState.withProfile(profile: UserProfile): GoalUiState {
    val goal = profile.goal
    val distance = if (profile.axis == Axis.RECORD) profile.targetDistanceMeters else goal?.distanceMeters
    val recordSeconds = goal?.targetTimeMs?.div(1_000)
    return copy(
        axis = profile.axis,
        durationMinutes =
            goal
                ?.durationMs
                ?.div(60_000)
                ?.toString()
                .orEmpty(),
        distanceKm = distance?.let(::kmText).orEmpty(),
        recordMinutes = recordSeconds?.div(60)?.toString().orEmpty(),
        recordSeconds =
            recordSeconds
                ?.rem(60)
                ?.toString()
                ?.padStart(2, '0')
                .orEmpty(),
    )
}

/** 미터를 km 입력 문자열로. 하프·풀처럼 소수가 있는 값도 그대로 둔다(21097.5 → "21.0975"). */
internal fun kmText(meters: Double): String =
    BigDecimal
        .valueOf(meters)
        .movePointLeft(3)
        .stripTrailingZeros()
        .toPlainString()

// 숫자와 소수점 하나만 남긴다.
private fun decimalText(text: String): String {
    val kept = text.filter { it.isDigit() || it == '.' }
    val dot = kept.indexOf('.')
    return if (dot < 0) kept else kept.substring(0, dot + 1) + kept.substring(dot + 1).replace(".", "")
}
