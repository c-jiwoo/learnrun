package com.learnrun.feature.onboarding.frequency

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSquareKey
import com.learnrun.core.designsystem.component.diorama.FirstRunHeading
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingFrame
import com.learnrun.feature.onboarding.OnboardingNextButton
import com.learnrun.feature.onboarding.OnboardingNotice
import com.learnrun.feature.onboarding.R
import com.learnrun.core.designsystem.R as DesignR

object FrequencyTestTags {
    const val MINUS = "onboarding_frequency_minus"
    const val PLUS = "onboarding_frequency_plus"
    const val COUNT = "onboarding_frequency_count"
    const val NEXT = "onboarding_frequency_next"

    val stepper = StepperTags(MINUS, COUNT, PLUS)
}

/** "일주일에 몇 번 달릴까요?" 단계(T050). 저장을 마치면 [onNext]로 알림 단계로 넘어간다. */
@Composable
fun FrequencyRoute(
    viewModel: FrequencyViewModel,
    onNext: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.savedSteps.collect { if (it == OnboardingStep.WEEKLY_FREQUENCY) onNext() }
    }
    FrequencyScreen(state = state, onDecrease = viewModel::decrease, onIncrease = viewModel::increase, onNext = viewModel::submit)
}

@Composable
fun FrequencyScreen(
    state: FrequencyUiState,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    OnboardingFrame(
        step = OnboardingStep.WEEKLY_FREQUENCY,
        scene = FirstRunScene.FREQUENCY,
        modifier = modifier,
        bottomBar = { OnboardingNextButton(enabled = state.loaded && !state.saving, tag = FrequencyTestTags.NEXT, onClick = onNext) },
    ) {
        FirstRunHeading(
            title = stringResource(R.string.onboarding_frequency_title),
            message = stringResource(R.string.onboarding_frequency_description),
        )
        LearnRunCard(Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
                FrequencyStepper(
                    count = state.count,
                    canDecrease = state.canDecrease,
                    canIncrease = state.canIncrease,
                    onDecrease = onDecrease,
                    onIncrease = onIncrease,
                    tags = FrequencyTestTags.stepper,
                )
                // 고를 수 있는 범위 눈금. 숫자는 −/+로만 바꾸고 눈금은 보여 주기만 한다.
                Row(
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    OnboardingRules.WEEKLY_FREQUENCY.forEach { n ->
                        LearnRunChoiceChip(
                            text = n.toString(),
                            selected = n == state.count,
                            onClick = null,
                            numeric = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.onboarding_frequency_unit, state.count),
                    style = LearnRunTheme.typography.label,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
        }
        if (state.saveFailed) {
            OnboardingNotice(stringResource(R.string.onboarding_save_failed))
        }
    }
}

/** −/+ 버튼 세 개의 test tag. 온보딩과 설정이 다른 tag를 쓴다. */
class StepperTags(
    val minus: String,
    val count: String,
    val plus: String,
)

/** 주간 빈도 −/+. 온보딩 주간 빈도 단계와 설정(US5)이 같이 쓴다. */
@Composable
internal fun FrequencyStepper(
    count: Int,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    tags: StepperTags,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunSquareKey(
            icon = DesignR.drawable.ic_lucide_minus,
            contentDescription = stringResource(R.string.onboarding_frequency_decrease),
            onClick = onDecrease,
            enabled = canDecrease,
            modifier = Modifier.testTag(tags.minus),
        )
        Text(
            text = count.toString(),
            style = LearnRunTheme.typography.numberHero,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.testTag(tags.count),
        )
        LearnRunSquareKey(
            icon = DesignR.drawable.ic_lucide_plus,
            contentDescription = stringResource(R.string.onboarding_frequency_increase),
            onClick = onIncrease,
            style = LearnRunKeycapStyle.PRIMARY,
            enabled = canIncrease,
            modifier = Modifier.testTag(tags.plus),
        )
    }
}

@Preview(name = "주 3회", widthDp = 390, heightDp = 900)
@Composable
private fun FrequencyScreenPreview() {
    LearnRunTheme { FrequencyScreen(FrequencyUiState(loaded = true, count = 3), onDecrease = {}, onIncrease = {}, onNext = {}) }
}
