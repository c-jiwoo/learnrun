package com.learnrun.feature.assessment.result

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTextStyles
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.assessment.AssessmentDimens
import com.learnrun.feature.assessment.AssessmentFormat
import com.learnrun.feature.assessment.R
import com.learnrun.feature.assessment.durationText

object AssessmentResultTestTags {
    const val NEXT = "assessment_result_next"

    fun exertion(level: Int) = "assessment_result_exertion_$level"
}

/** 결과 화면 route. 체감 강도까지 저장하면 [onProposal]로 제안 화면에 보낸다. 무효면 [onRetry]로 다시 잰다. */
@Composable
fun AssessmentResultRoute(
    viewModel: AssessmentResultViewModel,
    onProposal: (Id) -> Unit,
    onRetry: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val proposal by viewModel.proposal.collectAsStateWithLifecycle()
    LaunchedEffect(proposal) { proposal?.let(onProposal) }
    AssessmentResultScreen(
        state = state,
        onExertionSelected = viewModel::onExertionSelected,
        onNext = viewModel::onNext,
        onRetry = onRetry,
        onRetrySave = viewModel::retryInvalidSave,
    )
}

@Composable
fun AssessmentResultScreen(
    state: AssessmentResultUiState,
    onExertionSelected: (Int) -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onRetrySave: () -> Unit = {},
) {
    when (state) {
        AssessmentResultUiState.Loading -> {
            Column(
                modifier = modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
            }
        }

        AssessmentResultUiState.Missing -> {
            Text(
                text = stringResource(R.string.assessment_result_missing),
                modifier = modifier.padding(AssessmentDimens.screenPadding),
                style = MaterialTheme.typography.bodyLarge,
            )
        }

        is AssessmentResultUiState.Valid -> {
            ValidResult(state, onExertionSelected, onNext, modifier)
        }

        is AssessmentResultUiState.Invalid -> {
            InvalidResultScreen(state = state, onRetry = if (state.saveFailed) onRetrySave else onRetry, modifier = modifier)
        }
    }
}

@Composable
private fun ValidResult(
    state: AssessmentResultUiState.Valid,
    onExertionSelected: (Int) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier,
) {
    val time = LocalTimeFormatter.current
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AssessmentDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(AssessmentDimens.sectionGap),
    ) {
        Text(text = stringResource(R.string.assessment_result_title), style = MaterialTheme.typography.headlineSmall)
        Metric(stringResource(R.string.assessment_result_sustained), durationText(state.sustainedMs))
        Metric(stringResource(R.string.assessment_result_distance), AssessmentFormat.kilometers(state.distanceMeters))
        Metric(stringResource(R.string.assessment_result_pace), time.pace(state.comfortablePaceSecPerKm))
        Text(text = stringResource(R.string.assessment_result_exertion_title), style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap)) {
            EXERTION_LABELS.forEachIndexed { index, label ->
                val level = index + 1
                ExertionOption(
                    level = level,
                    label = stringResource(label),
                    selected = state.selectedExertion == level,
                    onSelect = { onExertionSelected(level) },
                )
            }
        }
        state.problem?.let { problem ->
            Text(
                text =
                    stringResource(
                        when (problem) {
                            ResultProblem.RULES_UNAVAILABLE -> R.string.assessment_result_rules_unavailable
                            ResultProblem.GOAL_UNAVAILABLE -> R.string.assessment_result_goal_unavailable
                            ResultProblem.SAVE_FAILED -> R.string.assessment_result_save_failed
                        },
                    ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.assessment_result_next),
            onClick = onNext,
            enabled = state.selectedExertion != null && !state.saving && state.problem != ResultProblem.GOAL_UNAVAILABLE,
            modifier = Modifier.heightIn(min = AssessmentDimens.primaryButtonHeight).testTag(AssessmentResultTestTags.NEXT),
        )
    }
}

@Composable
private fun Metric(
    label: String,
    value: String,
) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text = value, style = LearnRunTextStyles.metricMedium)
    }
}

// 토끼 표정 그림은 디자인 자산이 정해지면 붙인다. 그 전에는 단계 번호와 말로 고른다.
@Composable
private fun ExertionOption(
    level: Int,
    label: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    OutlinedCard(
        shape = RoundedCornerShape(AssessmentDimens.optionRadius),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = AssessmentDimens.minTouch)
                .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
                .testTag(AssessmentResultTestTags.exertion(level)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AssessmentDimens.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AssessmentDimens.itemGap),
        ) {
            RadioButton(selected = selected, onClick = null)
            Text(text = "$level  $label", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private val EXERTION_LABELS =
    listOf(
        R.string.assessment_exertion_1,
        R.string.assessment_exertion_2,
        R.string.assessment_exertion_3,
        R.string.assessment_exertion_4,
        R.string.assessment_exertion_5,
    )
