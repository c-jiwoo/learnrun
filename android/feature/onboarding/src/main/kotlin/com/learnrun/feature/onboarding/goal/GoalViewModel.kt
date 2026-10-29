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
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.OnboardingStepInput
import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import com.learnrun.core.domain.onboarding.port.WeightReading
import com.learnrun.core.domain.port.ProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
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
import java.util.Optional
import javax.inject.Inject

/**
 * 목표 화면 입력. 텍스트 칸 값을 그대로 들고 있다가 저장할 때만 001 Goal 단위로 바꾼다.
 * [distanceKm]는 달리는 거리·기록 줄이기의 목표 거리(km), [recordMinutes]·[recordSeconds]는 기록 줄이기의 목표 기록이다.
 * [weight]는 체중 줄이기의 현재 체중·목표 체중·기간 칸이다(US4).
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
    val weight: WeightGoalUiState = WeightGoalUiState(loaded = true),
)

/**
 * 온보딩 GOAL 단계(T041, research R3·R4·R8). 아직 이 단계를 저장하지 않았으면 경험별 추천 축을 미리 고르고,
 * 저장했으면 프로필 값을 보여 준다. 체중 줄이기를 고르면 체중 입력(T067 [WeightGoalSection])을 붙이고 현재 체중을 함께 저장한다(T068).
 * 스테이지는 체중 줄이기를 목표 없는 이어 달리는 시간 사다리로 진행한다(2026-10-29, 003·004 `ProfileStageTarget`).
 *
 * Health Connect 최근 체중은 [HealthWeightReader]가 Hilt에 연결돼 있을 때만 기본값으로 쓴다([OnboardingGoalModule]).
 */
@HiltViewModel
class GoalViewModel
    @Inject
    constructor(
        private val onboarding: OnboardingRepository,
        private val profiles: ProfileRepository,
        private val health: Optional<HealthWeightReader> = Optional.empty(),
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
                    if (goalSaved && profile.axis != null) {
                        GoalUiState(loaded = true, recommendedAxis = recommended).withProfile(profile)
                    } else {
                        GoalUiState(loaded = true, axis = recommended, recommendedAxis = recommended)
                            .copy(weight = WeightGoalUiState(loaded = true).withSaved(profile.currentWeightKg, null))
                    }
                // 기본값은 첫 화면을 띄운 뒤 읽는다. 연결·권한이 없거나 읽다 실패하면 null이다.
                val reading = health.orElse(null)?.let { reader -> readLatestOrNull(reader) }
                _state.update { it.copy(weight = it.weight.withHealthDefault(reading)) }
            }
        }

        fun selectAxis(axis: Axis) = edit { it.withAxis(axis) }

        fun changeDuration(text: String) = edit { it.withDuration(text) }

        fun changeDistance(text: String) = edit { it.withDistance(text) }

        fun choosePreset(meters: Double) = edit { it.copy(distanceKm = kmText(meters)) }

        fun changeRecordMinutes(text: String) = edit { it.withRecordMinutes(text) }

        fun changeRecordSeconds(text: String) = edit { it.withRecordSeconds(text) }

        fun changeCurrentWeight(text: String) = edit { it.copy(weight = it.weight.withCurrentKg(text)) }

        fun changeTargetWeight(text: String) = edit { it.copy(weight = it.weight.withTargetKg(text)) }

        fun changePeriodWeeks(text: String) = edit { it.copy(weight = it.weight.withPeriodWeeks(text)) }

        fun submit() {
            val current = _state.value
            val axis = current.axis ?: return
            if (!current.loaded || current.saving) return
            var input = current.toGoalInput()
            var currentWeightKg: Double? = null
            if (axis == Axis.WEIGHT) {
                when (val result = current.weight.weightSubmission()) {
                    is WeightSubmission.Blocked -> {
                        _state.update { it.copy(weight = result.state) }
                        return
                    }

                    is WeightSubmission.Ready -> {
                        input = result.input.goal
                        currentWeightKg = result.input.currentWeightKg
                    }
                }
            } else {
                val violations = current.goalViolations()
                if (violations.isNotEmpty()) {
                    _state.update { it.copy(violations = violations) }
                    return
                }
            }
            _state.update { it.copy(saving = true, saveFailed = false) }
            viewModelScope.launch {
                val patch = GoalProfileMapper.toPatch(axis, input)
                val answer = OnboardingStepInput.GoalAnswer(axis, patch, currentWeightKg, current.recommendedAxis)
                val result = onboarding.saveStep(answer)
                _state.update { it.copy(saving = false, saveFailed = result is DomainResult.Failure) }
                if (result is DomainResult.Success) saved.send(OnboardingStep.GOAL)
            }
        }

        // Health Connect 읽기가 실패해도 기본값만 건너뛰고 화면은 그대로 띄운다. 취소는 다시 던진다.
        private suspend fun readLatestOrNull(reader: HealthWeightReader): WeightReading? =
            runCatching { reader.latest() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()

        private fun edit(change: (GoalUiState) -> GoalUiState) {
            if (!_state.value.loaded) return
            _state.update { change(it).copy(violations = emptyList(), saveFailed = false) }
        }

        companion object {
            /** 달리기 기록 목표 축. 설정의 3칸 축 카드가 쓴다. 체중 줄이기는 설정에서 따로 보인다. */
            val RUNNING_AXES = listOf(Axis.DURATION, Axis.DISTANCE, Axis.RECORD)
        }
    }

// 온보딩 목표 단계와 설정(US5)이 같이 쓰는 입력 변경.
// 분은 120분·풀코스 목표 기록(최대 632분)을 넘는 값만 막으면 되므로 세 자리, 초는 두 자리다.
// 거리는 하프 "21.0975"까지 받으려고 일곱 글자다. 자릿수를 막아 Long 곱셈이 넘치지 않게 한다.
private const val MINUTES_DIGITS = 3
private const val SECONDS_DIGITS = 2
private const val DISTANCE_CHARS = 7

/** 축을 바꾸면 체중 칸의 위반·경고 표시를 지운다. 다시 체중 줄이기로 오면 경고를 처음부터 보여 준다. */
internal fun GoalUiState.withAxis(axis: Axis): GoalUiState =
    copy(axis = axis, weight = weight.copy(violations = emptyList(), warningShown = false))

internal fun GoalUiState.withDuration(text: String): GoalUiState = copy(durationMinutes = text.filter(Char::isDigit).take(MINUTES_DIGITS))

internal fun GoalUiState.withDistance(text: String): GoalUiState = copy(distanceKm = decimalText(text).take(DISTANCE_CHARS))

internal fun GoalUiState.withRecordMinutes(text: String): GoalUiState =
    copy(recordMinutes = text.filter(Char::isDigit).take(MINUTES_DIGITS))

internal fun GoalUiState.withRecordSeconds(text: String): GoalUiState =
    copy(recordSeconds = text.filter(Char::isDigit).take(SECONDS_DIGITS))

/** 목표 기록 칸을 [ms]로 채운다(US5 예상 기록 추천을 고를 때). */
internal fun GoalUiState.withRecordTime(ms: Long): GoalUiState {
    val seconds = ms / 1_000
    return copy(recordMinutes = (seconds / 60).toString(), recordSeconds = (seconds % 60).toString().padStart(2, '0'))
}

/** 숫자로 바꾸지 못한 칸은 비운 값이 아니라 범위 밖 입력이라 먼저 막고, 그다음 범위 규칙을 본다. */
internal fun GoalUiState.goalViolations(): List<GoalViolation> {
    val axis = axis ?: return emptyList()
    return inputViolations().ifEmpty { GoalInputValidator.validate(axis, toGoalInput(), null) }
}

/**
 * 비어 있지 않은데 숫자로 바꾸지 못한 칸(예: 거리 "."), 59를 넘는 초를 위반으로 돌려준다.
 * 빈 칸은 비워 둔 목표라 여기서 막지 않는다.
 */
internal fun GoalUiState.inputViolations(): List<GoalViolation> {
    fun unreadable(text: String) = text.isNotBlank() && text.toBigDecimalOrNull() == null
    val distanceField = if (axis == Axis.RECORD) "targetDistanceMeters" else "goal.distanceMeters"
    val recordTimeInvalid = unreadable(recordMinutes) || unreadable(recordSeconds) || (recordSeconds.toIntOrNull() ?: 0) > MAX_SECONDS
    return listOfNotNull(
        GoalViolation(GoalValidationCode.DURATION_OUT_OF_RANGE, "goal.durationMs").takeIf {
            axis == Axis.DURATION &&
                unreadable(durationMinutes)
        },
        GoalViolation(GoalValidationCode.DISTANCE_OUT_OF_RANGE, distanceField)
            .takeIf { (axis == Axis.DISTANCE || axis == Axis.RECORD) && unreadable(distanceKm) },
        GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs").takeIf { axis == Axis.RECORD && recordTimeInvalid },
    )
}

private const val MAX_SECONDS = 59

/** 화면 입력을 001 Goal 단위로 바꾼다. 빈 칸은 null(비워 둔 목표)이다. 숫자로 못 바꾸는 칸은 [inputViolations]가 먼저 막는다. */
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

internal fun GoalUiState.withProfile(profile: UserProfile): GoalUiState {
    val goal = profile.goal
    val distance = if (profile.axis == Axis.RECORD) profile.targetDistanceMeters else goal?.distanceMeters
    val recordSeconds = goal?.targetTimeMs?.div(1_000)
    return copy(
        axis = profile.axis,
        weight = weight.withSaved(profile.currentWeightKg, goal?.takeIf { profile.axis == Axis.WEIGHT }),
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
