package com.learnrun.feature.onboarding.experience

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import com.learnrun.feature.onboarding.OnboardingOption
import com.learnrun.feature.onboarding.R

object RunAnswerTestTags {
    const val NEXT = "onboarding_run_answer_next"
    const val MISSING = "onboarding_run_answer_missing"

    fun option(choice: RunAnswerChoice) = "onboarding_run_answer_${choice.name}"
}

/** "쉬지 않고 얼마나 달릴 수 있어요?" 단계(T029). 답하지 않으면 넘어가지 않고 안내한다(US1 AS5). */
@Composable
fun RunAnswerRoute(
    viewModel: ExperienceViewModel,
    onNext: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.savedSteps.collect { if (it == OnboardingStep.RUN_ANSWER) onNext() }
    }
    RunAnswerScreen(state = state, onSelect = viewModel::selectRunAnswer, onNext = viewModel::submitRunAnswer)
}

@Composable
fun RunAnswerScreen(
    state: ExperienceUiState,
    onSelect: (RunAnswerChoice) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OnboardingQuestion(
        title = stringResource(R.string.onboarding_run_answer_title),
        missing = state.missing,
        missingTag = RunAnswerTestTags.MISSING,
        saveFailed = state.saveFailed,
        enabled = state.loaded && !state.saving,
        nextTag = RunAnswerTestTags.NEXT,
        onNext = onNext,
        modifier = modifier,
        notice = if (state.invalidAnswer) stringResource(R.string.onboarding_run_answer_invalid) else null,
    ) {
        state.runAnswerChoices.forEach { choice ->
            OnboardingOption(
                text = stringResource(choice.label()),
                selected = state.runAnswer == choice,
                onClick = { onSelect(choice) },
                enabled = state.loaded,
                modifier = Modifier.testTag(RunAnswerTestTags.option(choice)),
            )
        }
    }
}

private fun RunAnswerChoice.label(): Int =
    when (this) {
        RunAnswerChoice.UNDER_5 -> R.string.onboarding_run_answer_under_5
        RunAnswerChoice.FROM_5_TO_10 -> R.string.onboarding_run_answer_5_to_10
        RunAnswerChoice.FROM_10_TO_20 -> R.string.onboarding_run_answer_10_to_20
        RunAnswerChoice.FROM_20_TO_30 -> R.string.onboarding_run_answer_20_to_30
        RunAnswerChoice.OVER_30 -> R.string.onboarding_run_answer_over_30
        RunAnswerChoice.UNKNOWN -> R.string.onboarding_run_answer_unknown
    }
