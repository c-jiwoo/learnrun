package com.learnrun.feature.onboarding.goal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.core.domain.input.TextInputFilter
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
import com.learnrun.core.domain.onboarding.OnboardingRules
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
 * [durationMinutes]는 시간 고정의 고정 시간, [targetDistanceKm]는 시간 고정의 선택 최종 목표 거리(km, 온보딩만 쓴다)다.
 * [distanceKm]는 거리 고정의 고정 거리(설정에서는 기록 줄이기의 목표 거리도), [recordMinutes]·[recordSeconds]는 목표 기록이다.
 */
data class GoalUiState(
    val loaded: Boolean = false,
    val axis: Axis? = null,
    val recommendedAxis: Axis = Axis.DURATION,
    val durationMinutes: String = "",
    val distanceKm: String = "",
    val targetDistanceKm: String = "",
    val recordMinutes: String = "",
    val recordSeconds: String = "",
    val violations: List<GoalViolation> = emptyList(),
    val saving: Boolean = false,
    val saveFailed: Boolean = false,
)

/**
 * 온보딩 GOAL 단계(T041·T181, research R3·R4·R8). 아직 이 단계를 저장하지 않았으면 경험별 추천 축을 미리 고르고,
 * 저장했으면 프로필 값을 보여 준다. 목표 종류는 시간 고정·거리 고정 두 개다(2026-11-09, FR-004).
 * 예전 체중 줄이기는 목표 값 없는 시간 고정으로, 예전 기록 줄이기는 거리 고정 + 목표 기록으로 보여 주고
 * 다시 저장하면 그 축으로 바뀐다(FR-005). 측정 전이라 추천 기록은 보여 주지 않는다(FR-029).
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
                    if (goalSaved && profile.axis != null) {
                        GoalUiState(loaded = true, recommendedAxis = recommended).withFixedGoalProfile(profile)
                    } else {
                        GoalUiState(loaded = true, axis = recommended, recommendedAxis = recommended)
                    }
            }
        }

        fun selectAxis(axis: Axis) = edit { it.withAxis(axis) }

        fun changeDuration(text: String) = edit { it.withDuration(text) }

        fun changeDistance(text: String) = edit { it.withDistance(text) }

        fun changeTargetDistance(text: String) = edit { it.withTargetDistance(text) }

        fun choosePreset(meters: Double) = edit { it.copy(distanceKm = kmText(meters)) }

        fun changeRecordMinutes(text: String) = edit { it.withRecordMinutes(text) }

        fun changeRecordSeconds(text: String) = edit { it.withRecordSeconds(text) }

        /** 시간 칸에서 초점이 빠지면 5분 단위·10~240분으로 맞춘다(019 research R19). */
        fun snapDuration() = edit { it.withSnappedDuration() }

        /** 거리 칸에서 초점이 빠지면 0.1km 단위·1~42.195km로 맞춘다. 프리셋 값은 그대로 둔다. */
        fun snapDistance() = edit { it.withSnappedDistance() }

        fun submit() {
            val current = _state.value
            val axis = current.axis?.fixedGoalAxis() ?: return
            if (!current.loaded || current.saving) return
            val violations = current.fixedGoalViolations()
            if (violations.isNotEmpty()) {
                _state.update { it.copy(violations = violations) }
                return
            }
            val input = current.toFixedGoalInput()
            _state.update { it.copy(saving = true, saveFailed = false) }
            viewModelScope.launch {
                val patch = GoalProfileMapper.toPatch(axis, input)
                val answer = OnboardingStepInput.GoalAnswer(axis, patch, null, current.recommendedAxis)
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
            /** 온보딩에서 고를 수 있는 목표 축. 시간 고정·거리 고정 두 개다(2026-11-09, FR-004). */
            val FIXED_GOAL_AXES = listOf(Axis.DURATION, Axis.DISTANCE)
        }
    }

// 온보딩 목표 단계와 설정(US5)이 같이 쓰는 입력 변경. 화면 칸과 같은 필터(019 FR-001, data-model "입력 필터")로 넘치는 값을 버린다.
// 시간은 240분까지, 목표 기록 분은 풀코스 1km당 15분(632분)까지, 초는 59까지다.
// 거리는 하프 "21.0975"까지 받으려고 소수 네 자리, 42.195km까지다. 시간 고정 목표 거리는 0.1km 단위라 소수 한 자리다(FR-029).
private const val RECORD_MINUTES_MAX = 632
private const val DISTANCE_MAX_KM = 42.195
private const val DISTANCE_FRACTION_DIGITS = 4
private const val TARGET_DISTANCE_MAX_KM = 99.9
private const val TARGET_DISTANCE_FRACTION_DIGITS = 1

internal val DURATION_FILTER: TextInputFilter = InputFilters.intRange(OnboardingRules.DURATION_MINUTES.last)
internal val DISTANCE_FILTER: TextInputFilter = InputFilters.decimalRange(DISTANCE_MAX_KM, DISTANCE_FRACTION_DIGITS)
internal val TARGET_DISTANCE_FILTER: TextInputFilter = InputFilters.decimalRange(TARGET_DISTANCE_MAX_KM, TARGET_DISTANCE_FRACTION_DIGITS)
internal val RECORD_MINUTES_FILTER: TextInputFilter = InputFilters.intRange(RECORD_MINUTES_MAX)
internal val RECORD_SECONDS_FILTER: TextInputFilter = InputFilters.minute

internal fun GoalUiState.withAxis(axis: Axis): GoalUiState = copy(axis = axis)

internal fun GoalUiState.withDuration(text: String): GoalUiState =
    copy(
        durationMinutes =
            DURATION_FILTER(durationMinutes, text) ?: durationMinutes,
    )

internal fun GoalUiState.withDistance(text: String): GoalUiState = copy(distanceKm = DISTANCE_FILTER(distanceKm, text) ?: distanceKm)

internal fun GoalUiState.withTargetDistance(text: String): GoalUiState =
    copy(targetDistanceKm = TARGET_DISTANCE_FILTER(targetDistanceKm, text) ?: targetDistanceKm)

internal fun GoalUiState.withRecordMinutes(text: String): GoalUiState =
    copy(recordMinutes = RECORD_MINUTES_FILTER(recordMinutes, text) ?: recordMinutes)

internal fun GoalUiState.withRecordSeconds(text: String): GoalUiState =
    copy(recordSeconds = RECORD_SECONDS_FILTER(recordSeconds, text) ?: recordSeconds)

/** 시간을 가장 가까운 5분 단위로 맞추고 10~240분 안에 넣는다. 비었거나 숫자가 아니면 그대로 둔다. */
internal fun GoalUiState.withSnappedDuration(): GoalUiState {
    val minutes = durationMinutes.toIntOrNull() ?: return this
    val step = OnboardingRules.DURATION_STEP_MINUTES
    val snapped = ((minutes + step / 2) / step * step).coerceIn(OnboardingRules.DURATION_MINUTES)
    return copy(durationMinutes = snapped.toString())
}

/** 거리를 가장 가까운 0.1km로 맞추고 1~42.195km 안에 넣는다. 하프·풀처럼 프리셋과 같은 값은 그대로 둔다. 42.2km 이상은 풀(42.195km)이 된다. */
internal fun GoalUiState.withSnappedDistance(): GoalUiState {
    val meters = distanceKm.toBigDecimalOrNull()?.movePointRight(3)?.toDouble() ?: return this
    if (meters in OnboardingRules.DISTANCE_PRESETS_METERS) return this
    val step = OnboardingRules.DISTANCE_STEP_METERS
    val range = OnboardingRules.DISTANCE_RANGE_METERS
    val snapped = (Math.round(meters / step) * step).coerceIn(range.start, range.endInclusive)
    return copy(distanceKm = kmText(snapped))
}

/** 목표 화면에서 빠진 필수 칸. 최종 목표를 넣으면 고정값이 필수가 된다(002 FR-005, 019 FR-005). */
enum class GoalRequiredField {
    DURATION,
    DISTANCE,
}

/**
 * 지금 채워야 하는 필수 칸. 시간 고정은 목표 거리를 넣었을 때 고정 시간, 거리 고정은 목표 기록을 넣었을 때 고정 거리가 필수다.
 * 화면은 이 칸에 처음부터 "필수"를 붙이고, 빠져 있으면 다음 버튼을 잠근다(019 research R19).
 */
internal fun GoalUiState.requiredFields(): Set<GoalRequiredField> =
    when (axis?.fixedGoalAxis()) {
        Axis.DURATION -> setOfNotNull(GoalRequiredField.DURATION.takeIf { targetDistanceKm.isNotBlank() })
        Axis.DISTANCE -> setOfNotNull(GoalRequiredField.DISTANCE.takeIf { recordMinutes.isNotBlank() || recordSeconds.isNotBlank() })
        else -> emptySet()
    }

/** 필수 칸 중 비어 있는 칸. 하나라도 있으면 다음 버튼을 잠근다. */
internal fun GoalUiState.missingRequired(): GoalRequiredField? =
    requiredFields().firstOrNull { field ->
        when (field) {
            GoalRequiredField.DURATION -> durationMinutes.isBlank()
            GoalRequiredField.DISTANCE -> distanceKm.isBlank()
        }
    }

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

/**
 * 목표 기록 위반이 1km당 상한보다 느려서인지 본다. 아니면 세계 기록보다 빠른 쪽 위반이다(FR-008).
 * 어느 쪽이든 코드는 `TARGET_TIME_OUT_OF_RANGE` 하나라 화면 문구만 여기서 가른다.
 */
internal fun GoalUiState.targetTimeTooSlow(): Boolean {
    val input = toGoalInput()
    val distance = input.distanceMeters?.takeIf { it > 0 } ?: return false
    val targetTimeMs = input.targetTimeMs ?: return false
    val secPerKm = targetTimeMs / 1_000.0 / (distance / 1_000.0)
    return secPerKm > OnboardingRules.TARGET_TIME_MAX_SEC_PER_KM
}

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

/**
 * 온보딩 목표 단계 검사(T181). 숫자로 못 바꾸는 칸, 최종 목표만 넣고 고정값을 비운 경우(FR-005), 범위 규칙 순서로 본다.
 * 설정 목표 화면도 같은 검사를 쓴다(T182).
 */
internal fun GoalUiState.fixedGoalViolations(): List<GoalViolation> {
    val axis = axis?.fixedGoalAxis() ?: return emptyList()
    val input = toFixedGoalInput()
    return fixedGoalInputViolations(axis).ifEmpty {
        listOfNotNull(GoalInputValidator.fixedValueViolation(axis, input)).ifEmpty {
            GoalInputValidator.validate(axis, input, null)
        }
    }
}

private fun GoalUiState.fixedGoalInputViolations(axis: Axis): List<GoalViolation> {
    fun unreadable(text: String) = text.isNotBlank() && text.toBigDecimalOrNull() == null
    val recordTimeInvalid = unreadable(recordMinutes) || unreadable(recordSeconds) || (recordSeconds.toIntOrNull() ?: 0) > MAX_SECONDS
    return when (axis) {
        Axis.DURATION -> {
            listOfNotNull(
                GoalViolation(GoalValidationCode.DURATION_OUT_OF_RANGE, "goal.durationMs").takeIf { unreadable(durationMinutes) },
                GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.distanceMeters").takeIf { unreadable(targetDistanceKm) },
            )
        }

        Axis.DISTANCE -> {
            listOfNotNull(
                GoalViolation(GoalValidationCode.DISTANCE_OUT_OF_RANGE, "goal.distanceMeters").takeIf { unreadable(distanceKm) },
                GoalViolation(GoalValidationCode.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs").takeIf { recordTimeInvalid },
            )
        }

        Axis.RECORD, Axis.WEIGHT -> {
            emptyList()
        }
    }
}

/** 온보딩 화면 입력을 001 Goal 단위로 바꾼다. 시간 고정은 고정 시간 + 목표 거리, 거리 고정은 고정 거리 + 목표 기록이다. */
internal fun GoalUiState.toFixedGoalInput(): GoalInput =
    when (axis?.fixedGoalAxis()) {
        Axis.DURATION -> {
            GoalInput(
                durationMs = durationMinutes.toLongOrNull()?.times(60_000),
                distanceMeters = targetDistanceKm.toMetersOrNull(),
            )
        }

        Axis.DISTANCE -> {
            GoalInput(distanceMeters = distanceKm.toMetersOrNull(), targetTimeMs = recordTimeMs())
        }

        else -> {
            GoalInput()
        }
    }

/** 시간 고정 목표 거리 위반이 0 이하 거리 때문인지 본다. 아니면 세계 기록보다 먼 쪽 위반이다(FR-029). */
internal fun GoalUiState.targetDistanceTooShort(): Boolean = targetDistanceKm.toBigDecimalOrNull()?.let { it.signum() <= 0 } ?: false

/** 온보딩 거리 고정 목표 기록이 1km당 상한보다 느린지 본다([targetTimeTooSlow]와 같은 기준). */
internal fun GoalUiState.fixedGoalTargetTimeTooSlow(): Boolean {
    if (axis?.fixedGoalAxis() != Axis.DISTANCE) return false
    val input = toFixedGoalInput()
    val distance = input.distanceMeters?.takeIf { it > 0 } ?: return false
    val targetTimeMs = input.targetTimeMs ?: return false
    return targetTimeMs / 1_000.0 / (distance / 1_000.0) > OnboardingRules.TARGET_TIME_MAX_SEC_PER_KM
}

/** 온보딩에서 저장할 축. 예전 기록 줄이기는 거리 고정으로 저장한다(FR-005, 2026-11-09). */
internal fun Axis.fixedGoalAxis(): Axis = if (this == Axis.RECORD) Axis.DISTANCE else this

/**
 * 저장한 프로필을 온보딩 화면 칸으로(T181). 예전 체중 줄이기는 목표 값 없는 시간 고정, 예전 기록 줄이기는 거리 고정 +
 * 목표 기록으로 보여 준다(FR-005). 시간 고정의 goal.distanceMeters는 최종 목표 거리 칸에 넣는다.
 */
internal fun GoalUiState.withFixedGoalProfile(profile: UserProfile): GoalUiState {
    val goal = profile.goal
    return when (profile.axis) {
        Axis.WEIGHT, null -> {
            copy(axis = Axis.DURATION)
        }

        Axis.DURATION -> {
            copy(
                axis = Axis.DURATION,
                durationMinutes =
                    goal
                        ?.durationMs
                        ?.div(60_000)
                        ?.toString()
                        .orEmpty(),
                targetDistanceKm = goal?.distanceMeters?.let(::kmText).orEmpty(),
            )
        }

        Axis.DISTANCE, Axis.RECORD -> {
            val distance = goal?.distanceMeters ?: profile.targetDistanceMeters
            copy(axis = Axis.DISTANCE, distanceKm = distance?.let(::kmText).orEmpty()).withRecordMs(goal?.targetTimeMs)
        }
    }
}

/** 목표 기록 칸을 저장 값 그대로 채운다. 예전에 초까지 저장한 값도 지우지 않는다(FR-008). */
internal fun GoalUiState.withRecordMs(ms: Long?): GoalUiState {
    val seconds = ms?.div(1_000)
    return copy(
        recordMinutes = seconds?.div(60)?.toString().orEmpty(),
        recordSeconds =
            seconds
                ?.rem(60)
                ?.toString()
                ?.padStart(2, '0')
                .orEmpty(),
    )
}

private fun GoalUiState.recordTimeMs(): Long? =
    if (recordMinutes.isBlank() && recordSeconds.isBlank()) {
        null
    } else {
        ((recordMinutes.toLongOrNull() ?: 0) * 60 + (recordSeconds.toLongOrNull() ?: 0)) * 1_000
    }

private fun String.toMetersOrNull(): Double? = toBigDecimalOrNull()?.movePointRight(3)?.toDouble()

/** 저장한 프로필을 화면 칸으로. 예전 체중 줄이기 목표는 목표 값 없는 시간으로 보여 준다. */
internal fun GoalUiState.withProfile(profile: UserProfile): GoalUiState {
    if (profile.axis == Axis.WEIGHT) return copy(axis = Axis.DURATION)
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
