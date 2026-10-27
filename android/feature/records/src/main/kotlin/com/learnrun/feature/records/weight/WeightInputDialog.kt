package com.learnrun.feature.records.weight

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import com.learnrun.core.designsystem.component.LearnRunFormDialog
import com.learnrun.core.designsystem.component.LearnRunTextField
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.R

@Composable
fun WeightInputDialog(
    state: WeightInputState,
    onDate: (String) -> Unit,
    onTime: (String) -> Unit,
    onKg: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    LearnRunFormDialog(
        stringResource(R.string.weight_input_title),
        stringResource(if (state.saving) R.string.weight_saving else R.string.weight_save),
        stringResource(R.string.weight_cancel),
        onSave,
        onDismiss,
        enabled = !state.saving,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            LearnRunTextField(
                state.date,
                onDate,
                stringResource(R.string.weight_date),
                Modifier.testTag("weight_date"),
                errorText = state.dateError?.let { inputErrorText(it) },
                enabled = !state.saving,
            )
            LearnRunTextField(
                state.time,
                onTime,
                stringResource(R.string.weight_time),
                Modifier.testTag("weight_time"),
                errorText = state.timeError?.let { inputErrorText(it) },
                enabled = !state.saving,
            )
            Text(state.zone.id, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
            LearnRunTextField(
                state.kg,
                onKg,
                stringResource(R.string.weight_kg),
                Modifier.testTag("weight_kg"),
                errorText = state.kgError?.let { inputErrorText(it) },
                enabled = !state.saving,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
}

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
