package com.learnrun.feature.records.weight

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunDateWheelModalSheet
import com.learnrun.core.designsystem.component.LearnRunFormDialog
import com.learnrun.core.designsystem.component.LearnRunNumberWheelModalSheet
import com.learnrun.core.designsystem.component.LearnRunPickerField
import com.learnrun.core.designsystem.component.LearnRunTimeInputModalSheet
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.feature.records.R
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 체중 입력 창에서 지금 열려 있는 휠 시트. */
private enum class WeightPicker {
    DATE,
    TIME,
    KG,
}

/**
 * 체중 기록 입력 창(011). 날짜·시각·체중을 직접 치지 않고 휠로만 고른다(019 FR-004). 체중은 가입·프로필과 같은 30.0~200.0kg 0.1 단위 휠,
 * 날짜는 오늘까지의 연·월·일 휠, 시각은 알림 시간과 같은 "휠 / 직접 입력" 시트다. 미래 시각은 저장 때 [WeightInputError.FUTURE]로 막는다.
 */
@Composable
fun WeightInputDialog(
    state: WeightInputState,
    onDate: (String) -> Unit,
    onTime: (String) -> Unit,
    onKg: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    var picker by rememberSaveable { mutableStateOf<WeightPicker?>(null) }
    LearnRunFormDialog(
        stringResource(R.string.weight_input_title),
        stringResource(if (state.saving) R.string.weight_saving else R.string.weight_save),
        stringResource(R.string.weight_cancel),
        onSave,
        onDismiss,
        enabled = !state.saving,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            LearnRunPickerField(
                value = state.date,
                onClick = { picker = WeightPicker.DATE },
                label = stringResource(R.string.weight_date),
                fieldModifier = Modifier.testTag("weight_date"),
                errorText = state.dateError?.let { inputErrorText(it) },
                enabled = !state.saving,
            )
            LearnRunPickerField(
                value = state.time,
                onClick = { picker = WeightPicker.TIME },
                label = stringResource(R.string.weight_time),
                fieldModifier = Modifier.testTag("weight_time"),
                errorText = state.timeError?.let { inputErrorText(it) },
                enabled = !state.saving,
            )
            Text(state.zone.id, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
            LearnRunPickerField(
                value = state.kg,
                onClick = { picker = WeightPicker.KG },
                label = stringResource(R.string.weight_kg),
                placeholder = stringResource(R.string.weight_kg_placeholder),
                suffix = stringResource(R.string.weight_kg_unit),
                fieldModifier = Modifier.testTag("weight_kg"),
                errorText = state.kgError?.let { inputErrorText(it) },
                enabled = !state.saving,
            )
            state.saveError?.let {
                Text(
                    inputErrorText(it),
                    color = LearnRunTheme.colors.cautionText,
                    style = LearnRunTheme.typography.bodySmall,
                )
            }
        }
    }
    when (picker) {
        WeightPicker.DATE -> {
            LearnRunDateWheelModalSheet(
                title = stringResource(R.string.weight_date),
                initial = runCatching { LocalDate.parse(state.date) }.getOrDefault(state.today),
                min = state.today.minusYears(DATE_YEARS_BACK),
                max = state.today,
                onConfirm = {
                    onDate(it.toString())
                    picker = null
                },
                onDismissRequest = { picker = null },
            )
        }

        WeightPicker.TIME -> {
            LearnRunTimeInputModalSheet(
                title = stringResource(R.string.weight_time),
                initial = runCatching { LocalTime.parse(state.time) }.getOrDefault(LocalTime.NOON),
                onConfirm = {
                    onTime(it.format(TIME_FORMAT))
                    picker = null
                },
                onDismissRequest = { picker = null },
                hourFilter = InputFilters.hour12,
                minuteFilter = InputFilters.minute,
            )
        }

        WeightPicker.KG -> {
            LearnRunNumberWheelModalSheet(
                title = stringResource(R.string.weight_kg),
                value = state.kg.toDoubleOrNull() ?: DEFAULT_KG,
                min = MIN_KG,
                max = MAX_KG,
                unit = stringResource(R.string.weight_kg_unit),
                onConfirm = {
                    onKg(BigDecimal.valueOf(it).setScale(1, RoundingMode.HALF_UP).toPlainString())
                    picker = null
                },
                onDismissRequest = { picker = null },
            )
        }

        null -> {
            Unit
        }
    }
}

// 체중 범위는 011 체중 기록 규칙(30~200kg, 0.1kg)과 같다. 값이 없으면 019 spec 가정의 65.0kg에서 시작한다.
private const val MIN_KG = 30.0
private const val MAX_KG = 200.0
private const val DEFAULT_KG = 65.0

// 날짜 휠은 오늘부터 이만큼 앞까지 보여 준다.
private const val DATE_YEARS_BACK = 10L
private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@Composable
private fun inputErrorText(error: WeightInputError): String =
    stringResource(
        when (error) {
            WeightInputError.DATE -> R.string.weight_invalid_date
            WeightInputError.TIME -> R.string.weight_invalid_time
            WeightInputError.RANGE -> R.string.weight_invalid_kg
            WeightInputError.FUTURE -> R.string.weight_future
            WeightInputError.SAVE -> R.string.weight_save_error
        },
    )
