package com.learnrun.feature.onboarding.experience

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunChoiceCard
import com.learnrun.core.designsystem.component.LearnRunRadioMark
import com.learnrun.core.designsystem.component.animatedProgress
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.RunAnswerChoice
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
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.savedSteps.collect { if (it == OnboardingStep.RUN_ANSWER) onNext() }
    }
    RunAnswerScreen(state = state, onSelect = viewModel::selectRunAnswer, onNext = viewModel::submitRunAnswer, onBack = onBack)
}

@Composable
fun RunAnswerScreen(
    state: ExperienceUiState,
    onSelect: (RunAnswerChoice) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    OnboardingQuestion(
        step = OnboardingStep.RUN_ANSWER,
        scene = FirstRunScene.RUN_ANSWER,
        title = stringResource(R.string.onboarding_run_answer_title),
        missing = state.missing,
        missingTag = RunAnswerTestTags.MISSING,
        saveFailed = state.saveFailed,
        enabled = state.loaded && !state.saving,
        nextTag = RunAnswerTestTags.NEXT,
        onNext = onNext,
        modifier = modifier,
        onBack = onBack,
        notice = if (state.invalidAnswer) stringResource(R.string.onboarding_run_answer_invalid) else null,
        optionGap = LearnRunTheme.spacing.sm,
    ) {
        state.runAnswerChoices.forEach { choice ->
            RunAnswerOption(
                label = stringResource(choice.label()),
                length = choice.length(),
                selected = state.runAnswer == choice,
                onClick = { onSelect(choice) },
                enabled = state.loaded,
                modifier = Modifier.testTag(RunAnswerTestTags.option(choice)),
            )
        }
    }
}

/** 답 하나. 라벨 오른쪽 막대 길이로 구간의 대략적인 길이를 보여 준다. 길이를 모르는 답은 막대 없이 둔다. */
@Composable
private fun RunAnswerOption(
    label: String,
    length: Float?,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.pill
    LearnRunChoiceCard(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.cardPadding, end = spacing.section),
    ) {
        Row(
            // 답이 여섯 개까지 늘어나도 다음 키가 화면 안에 들도록 경험 카드보다 위아래를 조금 줄인다.
            modifier = Modifier.align(Alignment.CenterStart).padding(vertical = spacing.md),
            horizontalArrangement = Arrangement.spacedBy(spacing.section),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = LearnRunTheme.typography.title,
                color =
                    when {
                        !enabled -> colors.textDisabled
                        selected -> colors.primaryText
                        else -> colors.textPrimary
                    },
                // 막대가 없는 답("잘 모르겠어요")은 라벨이 막대 자리까지 써서 한 줄에 든다.
                modifier = Modifier.weight(if (length != null) LABEL_WEIGHT else LABEL_WEIGHT + BAR_WEIGHT),
            )
            if (length != null) {
                // 고르면 막대가 주요 그라데이션으로 바뀌고, 길이는 처음 그릴 때 왼쪽부터 찬다.
                val fill: Brush = if (selected) colors.primary.brush() else SolidColor(colors.controlBorder)
                val filled by animatedProgress(target = length)
                Box(
                    Modifier
                        .weight(BAR_WEIGHT)
                        .height(LearnRunTheme.sizes.runProgressBar)
                        .clip(shape)
                        .background(colors.surfaceSunken),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(filled)
                            .clip(shape)
                            .background(fill),
                    )
                }
            }
            LearnRunRadioMark(selected = selected)
        }
    }
}

// 라벨과 막대가 한 줄을 나누는 비율.
private const val LABEL_WEIGHT = 0.3f
private const val BAR_WEIGHT = 0.7f

private fun RunAnswerChoice.label(): Int =
    when (this) {
        RunAnswerChoice.UNDER_5 -> R.string.onboarding_run_answer_under_5
        RunAnswerChoice.FROM_5_TO_10 -> R.string.onboarding_run_answer_5_to_10
        RunAnswerChoice.FROM_10_TO_20 -> R.string.onboarding_run_answer_10_to_20
        RunAnswerChoice.FROM_20_TO_30 -> R.string.onboarding_run_answer_20_to_30
        RunAnswerChoice.OVER_30 -> R.string.onboarding_run_answer_over_30
        RunAnswerChoice.UNKNOWN -> R.string.onboarding_run_answer_unknown
    }

// 막대 길이는 구간의 대략적인 길이(30분 이상을 1로 본다).
private fun RunAnswerChoice.length(): Float? =
    when (this) {
        RunAnswerChoice.UNDER_5 -> 0.14f
        RunAnswerChoice.FROM_5_TO_10 -> 0.32f
        RunAnswerChoice.FROM_10_TO_20 -> 0.56f
        RunAnswerChoice.FROM_20_TO_30 -> 0.78f
        RunAnswerChoice.OVER_30 -> 1f
        RunAnswerChoice.UNKNOWN -> null
    }

@Preview(name = "달린 시간 · 10~20분 고름", widthDp = 390, heightDp = 1000)
@Composable
private fun RunAnswerScreenPreview() {
    LearnRunTheme {
        RunAnswerScreen(
            ExperienceUiState(loaded = true, experience = Experience.NEW, runAnswer = RunAnswerChoice.FROM_10_TO_20),
            onSelect = {},
            onNext = {},
        )
    }
}
