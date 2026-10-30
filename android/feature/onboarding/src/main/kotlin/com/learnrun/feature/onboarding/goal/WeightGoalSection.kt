package com.learnrun.feature.onboarding.goal

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.onboarding.GoalInputValidator
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import com.learnrun.core.domain.onboarding.port.WeightReading
import com.learnrun.feature.onboarding.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate

object WeightGoalTestTags {
    const val CURRENT = "onboarding_weight_current"
    const val DEFAULT_DATE = "onboarding_weight_default_date"
    const val TARGET = "onboarding_weight_target"
    const val PERIOD = "onboarding_weight_period"
    const val WARNING = "onboarding_weight_warning"
    const val ERROR = "onboarding_weight_error"
    const val SAVE = "onboarding_weight_save"
}

/** 체중 줄이기 입력. 텍스트 칸 값을 그대로 들고 있다가 저장할 때만 숫자로 바꾼다. */
data class WeightGoalUiState(
    val loaded: Boolean = false,
    val currentKg: String = "",
    val targetKg: String = "",
    val periodWeeks: String = "",
    /** 현재 체중 칸을 Health Connect 최근 기록으로 채웠으면 그 날짜. */
    val defaultMeasuredOn: LocalDate? = null,
    val violations: List<GoalViolation> = emptyList(),
    val warningShown: Boolean = false,
)

/** 저장할 값. 체중은 011 `addManual`로, 목표는 프로필 goal로 저장한다(T066·T068). */
data class WeightGoalInput(
    val currentWeightKg: Double,
    val goal: GoalInput,
)

/**
 * 체중 줄이기 입력(T067, spec US4 AS1~AS4, FR-009~013). 현재 체중은 꼭 받고 목표 체중·기간은 비워 둘 수 있다.
 * Health Connect 최근 체중이 30~200kg 안이면 기본값으로 채운다. 주당 감량이 1kg을 넘으면 한 번만 알리고 다시 누르면 저장한다.
 *
 * 온보딩 목표 화면은 [GoalViewModel]이 같은 상태 함수([withCurrentKg]·[weightSubmission] 등)로 체중 입력을 들고 있다(T068).
 * 이 ViewModel은 체중 입력만 따로 띄울 때 쓴다.
 * `HealthWeightReader`의 실제 바인딩은 T085에서 연결했다.
 */
class WeightGoalViewModel(
    private val health: HealthWeightReader,
) : ViewModel() {
    private val _state = MutableStateFlow(WeightGoalUiState())
    val state: StateFlow<WeightGoalUiState> = _state.asStateFlow()

    private val submittedInputs = Channel<WeightGoalInput>(Channel.BUFFERED)

    /** 검사를 통과하고 경고도 확인한 입력을 한 번 내보낸다. */
    val submitted: Flow<WeightGoalInput> = submittedInputs.receiveAsFlow()

    init {
        viewModelScope.launch {
            _state.value = WeightGoalUiState(loaded = true).withHealthDefault(health.latest())
        }
    }

    fun changeCurrent(text: String) = edit { it.withCurrentKg(text) }

    fun changeTarget(text: String) = edit { it.withTargetKg(text) }

    fun changePeriod(text: String) = edit { it.withPeriodWeeks(text) }

    fun submit() {
        val current = _state.value
        if (!current.loaded) return
        when (val result = current.weightSubmission()) {
            is WeightSubmission.Blocked -> _state.value = result.state
            is WeightSubmission.Ready -> viewModelScope.launch { submittedInputs.send(result.input) }
        }
    }

    private fun edit(change: (WeightGoalUiState) -> WeightGoalUiState) {
        if (!_state.value.loaded) return
        _state.update(change)
    }
}

// 200.0까지 다섯 글자, 소수 둘째 자리를 넣어 단위 위반을 알리려고 한 글자 더 받는다.
private const val KG_CHARS = 6
private const val PERIOD_DIGITS = 2

// 값을 바꾸면 위반 표시를 지우고 경고를 다시 보여 준다.
internal fun WeightGoalUiState.withCurrentKg(text: String): WeightGoalUiState =
    copy(currentKg = decimalText(text).take(KG_CHARS), defaultMeasuredOn = null, violations = emptyList(), warningShown = false)

internal fun WeightGoalUiState.withTargetKg(text: String): WeightGoalUiState =
    copy(targetKg = decimalText(text).take(KG_CHARS), violations = emptyList(), warningShown = false)

internal fun WeightGoalUiState.withPeriodWeeks(text: String): WeightGoalUiState =
    copy(periodWeeks = text.filter(Char::isDigit).take(PERIOD_DIGITS), violations = emptyList(), warningShown = false)

/** 현재 체중 칸이 비어 있을 때만 Health Connect 최근 기록(30~200kg)으로 채운다(FR-011). */
internal fun WeightGoalUiState.withHealthDefault(reading: WeightReading?): WeightGoalUiState {
    val usable = reading?.takeIf { it.weightKg in OnboardingRules.WEIGHT_KG }
    if (usable == null || currentKg.isNotBlank()) return this
    return copy(currentKg = kgText(usable.weightKg), defaultMeasuredOn = usable.measuredOn)
}

/** 저장한 프로필 값(현재 체중·목표 체중·기간)으로 칸을 채운다. */
internal fun WeightGoalUiState.withSaved(
    currentWeightKg: Double?,
    goal: Goal?,
): WeightGoalUiState =
    copy(
        currentKg = currentWeightKg?.let(::kgText).orEmpty(),
        targetKg = goal?.targetWeightKg?.let(::kgText).orEmpty(),
        periodWeeks = goal?.periodWeeks?.toString().orEmpty(),
        defaultMeasuredOn = null,
    )

/** 저장 버튼을 눌렀을 때의 결과. 위반이 있거나 처음 보는 경고면 [Blocked]의 상태를 보여 준다. */
internal sealed interface WeightSubmission {
    data class Blocked(
        val state: WeightGoalUiState,
    ) : WeightSubmission

    data class Ready(
        val input: WeightGoalInput,
    ) : WeightSubmission
}

/** 검사(현재 체중 필수·범위·목표 체중 < 현재)를 하고, 주당 1kg 초과 감량이면 한 번만 경고한다. */
internal fun WeightGoalUiState.weightSubmission(): WeightSubmission {
    val currentKgValue = currentKg.toDoubleOrNull()
    val input = GoalInput(targetWeightKg = targetKg.toDoubleOrNull(), periodWeeks = periodWeeks.toIntOrNull())
    val violations = unreadable().ifEmpty { GoalInputValidator.validate(Axis.WEIGHT, input, currentKgValue) }
    return when {
        violations.isNotEmpty() -> WeightSubmission.Blocked(copy(violations = violations))
        GoalInputValidator.weightLossWarning(input, currentKgValue) && !warningShown -> WeightSubmission.Blocked(copy(warningShown = true))
        else -> WeightSubmission.Ready(WeightGoalInput(requireNotNull(currentKgValue), input))
    }
}

// 숫자로 바꾸지 못한 칸은 비운 값이 아니라 범위 밖 입력이다.
private fun WeightGoalUiState.unreadable(): List<GoalViolation> {
    fun bad(text: String) = text.isNotBlank() && text.toBigDecimalOrNull() == null
    return listOfNotNull(
        GoalViolation(GoalValidationCode.WEIGHT_OUT_OF_RANGE, "currentWeightKg").takeIf { bad(currentKg) },
        GoalViolation(GoalValidationCode.WEIGHT_OUT_OF_RANGE, "goal.targetWeightKg").takeIf { bad(targetKg) },
    )
}

private fun kgText(kg: Double): String = BigDecimal.valueOf(kg).stripTrailingZeros().toPlainString()

// 숫자와 소수점 하나만 남긴다.
private fun decimalText(text: String): String {
    val kept = text.filter { it.isDigit() || it == '.' }
    val dot = kept.indexOf('.')
    return if (dot < 0) kept else kept.substring(0, dot + 1) + kept.substring(dot + 1).replace(".", "")
}

/** 체중 입력을 따로 띄울 때 쓰는 화면. 저장 버튼을 누르면 검사·경고를 거친 값을 [onSubmitted]로 넘긴다. */
@Composable
fun WeightGoalRoute(
    viewModel: WeightGoalViewModel,
    onSubmitted: (WeightGoalInput) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.submitted.collect(onSubmitted)
    }
    FirstRunScaffold(
        scene = FirstRunScene.GOAL,
        bottomBar = {
            LearnRunKeycapButton(
                text = stringResource(R.string.onboarding_next),
                onClick = viewModel::submit,
                enabled = state.loaded,
                modifier = Modifier.testTag(WeightGoalTestTags.SAVE),
            )
        },
    ) {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
                WeightGoalSection(
                    state = state,
                    onCurrentChange = viewModel::changeCurrent,
                    onTargetChange = viewModel::changeTarget,
                    onPeriodChange = viewModel::changePeriod,
                )
            }
        }
    }
}

/** 현재 체중·목표 체중·기간 칸과 안내. 온보딩 목표 단계와 설정(US5 T079)이 같이 쓴다. */
@Composable
fun WeightGoalSection(
    state: WeightGoalUiState,
    onCurrentChange: (String) -> Unit,
    onTargetChange: (String) -> Unit,
    onPeriodChange: (String) -> Unit,
) {
    val colors = LearnRunTheme.colors
    WeightField(
        state.currentKg,
        onCurrentChange,
        R.string.onboarding_weight_current,
        R.string.onboarding_weight_current_placeholder,
        WeightGoalTestTags.CURRENT,
        decimal = true,
    )
    state.defaultMeasuredOn?.let { date ->
        Text(
            text = stringResource(R.string.onboarding_weight_default_date, date.monthValue, date.dayOfMonth),
            style = LearnRunTheme.typography.caption,
            color = colors.textSecondary,
            modifier = Modifier.testTag(WeightGoalTestTags.DEFAULT_DATE),
        )
    }
    WeightField(
        state.targetKg,
        onTargetChange,
        R.string.onboarding_weight_target,
        R.string.onboarding_weight_target_placeholder,
        WeightGoalTestTags.TARGET,
        decimal = true,
    )
    WeightField(
        state.periodWeeks,
        onPeriodChange,
        R.string.onboarding_weight_period,
        R.string.onboarding_weight_period_placeholder,
        WeightGoalTestTags.PERIOD,
        decimal = false,
    )
    Text(
        text = stringResource(R.string.onboarding_weight_hint),
        style = LearnRunTheme.typography.caption,
        color = colors.textSecondary,
    )
    state.violations.firstOrNull()?.let {
        Text(
            text = stringResource(weightErrorText(it.code)),
            color = colors.cautionText,
            style = LearnRunTheme.typography.bodySmall,
            modifier = Modifier.testTag(WeightGoalTestTags.ERROR),
        )
    }
    if (state.warningShown) {
        Text(
            text = stringResource(R.string.onboarding_weight_warning),
            color = colors.cautionText,
            style = LearnRunTheme.typography.bodySmall,
            modifier = Modifier.testTag(WeightGoalTestTags.WARNING),
        )
    }
}

@Composable
private fun WeightField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    @StringRes placeholder: Int,
    tag: String,
    decimal: Boolean,
) {
    LearnRunTextField(
        value = value,
        onValueChange = onChange,
        label = stringResource(label),
        placeholder = stringResource(placeholder),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

@StringRes
private fun weightErrorText(code: String): Int =
    when (code) {
        GoalValidationCode.CURRENT_WEIGHT_REQUIRED -> R.string.onboarding_weight_error_required
        GoalValidationCode.WEIGHT_OUT_OF_RANGE -> R.string.onboarding_weight_error_range
        GoalValidationCode.WEIGHT_STEP_MISMATCH -> R.string.onboarding_weight_error_step
        GoalValidationCode.TARGET_WEIGHT_NOT_LOWER -> R.string.onboarding_weight_error_not_lower
        GoalValidationCode.PERIOD_OUT_OF_RANGE -> R.string.onboarding_weight_error_period
        else -> R.string.onboarding_save_failed
    }
