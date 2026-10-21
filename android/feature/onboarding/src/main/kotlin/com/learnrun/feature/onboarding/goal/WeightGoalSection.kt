package com.learnrun.feature.onboarding.goal

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.onboarding.GoalInputValidator
import com.learnrun.core.domain.onboarding.GoalValidationCode
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.port.HealthWeightReader
import com.learnrun.feature.onboarding.OnboardingDimens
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
 * 체중 목표는 004 후속 설계 전까지 목표 화면·설정에 붙이지 않는다(US4 진입 조건). `HealthWeightReader`가 Hilt에 아직 없어
 * `@HiltViewModel`을 붙이지 않았고, 화면에 붙일 때(T068) 주입을 연결한다.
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
            val reading = health.latest()?.takeIf { it.weightKg in OnboardingRules.WEIGHT_KG }
            _state.value =
                WeightGoalUiState(
                    loaded = true,
                    currentKg = reading?.weightKg?.let(::kgText).orEmpty(),
                    defaultMeasuredOn = reading?.measuredOn,
                )
        }
    }

    fun changeCurrent(text: String) = edit { it.copy(currentKg = decimalText(text).take(KG_CHARS), defaultMeasuredOn = null) }

    fun changeTarget(text: String) = edit { it.copy(targetKg = decimalText(text).take(KG_CHARS)) }

    fun changePeriod(text: String) = edit { it.copy(periodWeeks = text.filter(Char::isDigit).take(PERIOD_DIGITS)) }

    fun submit() {
        val current = _state.value
        if (!current.loaded) return
        val currentKg = current.currentKg.toDoubleOrNull()
        val input = GoalInput(targetWeightKg = current.targetKg.toDoubleOrNull(), periodWeeks = current.periodWeeks.toIntOrNull())
        val violations = current.unreadable().ifEmpty { GoalInputValidator.validate(Axis.WEIGHT, input, currentKg) }
        if (violations.isNotEmpty()) {
            _state.update { it.copy(violations = violations) }
            return
        }
        if (GoalInputValidator.weightLossWarning(input, currentKg) && !current.warningShown) {
            _state.update { it.copy(warningShown = true) }
            return
        }
        viewModelScope.launch { submittedInputs.send(WeightGoalInput(requireNotNull(currentKg), input)) }
    }

    private fun edit(change: (WeightGoalUiState) -> WeightGoalUiState) {
        if (!_state.value.loaded) return
        // 값을 바꾸면 경고를 다시 보여 준다.
        _state.update { change(it).copy(violations = emptyList(), warningShown = false) }
    }

    private companion object {
        // 200.0까지 다섯 글자, 소수 둘째 자리를 넣어 단위 위반을 알리려고 한 글자 더 받는다.
        const val KG_CHARS = 6
        const val PERIOD_DIGITS = 2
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
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OnboardingDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(OnboardingDimens.sectionGap),
    ) {
        WeightGoalSection(
            state = state,
            onCurrentChange = viewModel::changeCurrent,
            onTargetChange = viewModel::changeTarget,
            onPeriodChange = viewModel::changePeriod,
        )
        LearnRunPrimaryButton(
            text = stringResource(R.string.onboarding_next),
            onClick = viewModel::submit,
            enabled = state.loaded,
            modifier = Modifier.testTag(WeightGoalTestTags.SAVE),
        )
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
    WeightField(state.currentKg, onCurrentChange, R.string.onboarding_weight_current, WeightGoalTestTags.CURRENT, decimal = true)
    state.defaultMeasuredOn?.let { date ->
        Text(
            text = stringResource(R.string.onboarding_weight_default_date, date.monthValue, date.dayOfMonth),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(WeightGoalTestTags.DEFAULT_DATE),
        )
    }
    WeightField(state.targetKg, onTargetChange, R.string.onboarding_weight_target, WeightGoalTestTags.TARGET, decimal = true)
    WeightField(state.periodWeeks, onPeriodChange, R.string.onboarding_weight_period, WeightGoalTestTags.PERIOD, decimal = false)
    Text(
        text = stringResource(R.string.onboarding_weight_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    state.violations.firstOrNull()?.let {
        Text(
            text = stringResource(weightErrorText(it.code)),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(WeightGoalTestTags.ERROR),
        )
    }
    if (state.warningShown) {
        Text(
            text = stringResource(R.string.onboarding_weight_warning),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag(WeightGoalTestTags.WARNING),
        )
    }
}

@Composable
private fun WeightField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    tag: String,
    decimal: Boolean,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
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
