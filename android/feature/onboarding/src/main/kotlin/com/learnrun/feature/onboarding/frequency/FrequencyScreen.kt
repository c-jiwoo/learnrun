package com.learnrun.feature.onboarding.frequency

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.theme.LearnRunTextStyles
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingDimens
import com.learnrun.feature.onboarding.R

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
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OnboardingDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(OnboardingDimens.sectionGap),
    ) {
        Text(
            text = stringResource(R.string.onboarding_frequency_title),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
        )
        Text(
            text = stringResource(R.string.onboarding_frequency_description),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FrequencyStepper(
            count = state.count,
            canDecrease = state.canDecrease,
            canIncrease = state.canIncrease,
            onDecrease = onDecrease,
            onIncrease = onIncrease,
            tags = FrequencyTestTags.stepper,
        )
        Text(
            text = stringResource(R.string.onboarding_frequency_unit, state.count),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        if (state.saveFailed) {
            Text(
                text = stringResource(R.string.onboarding_save_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.onboarding_next),
            onClick = onNext,
            enabled = state.loaded && !state.saving,
            modifier = Modifier.testTag(FrequencyTestTags.NEXT),
        )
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
    val decreaseLabel = stringResource(R.string.onboarding_frequency_decrease)
    val increaseLabel = stringResource(R.string.onboarding_frequency_increase)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(OnboardingDimens.sectionGap, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = onDecrease,
            enabled = canDecrease,
            modifier =
                Modifier
                    .size(OnboardingDimens.stepperButton)
                    .semantics { contentDescription = decreaseLabel }
                    .testTag(tags.minus),
        ) { Text("−") }
        Text(
            text = count.toString(),
            style = LearnRunTextStyles.metricLarge,
            modifier = Modifier.testTag(tags.count),
        )
        OutlinedButton(
            onClick = onIncrease,
            enabled = canIncrease,
            modifier =
                Modifier
                    .size(OnboardingDimens.stepperButton)
                    .semantics { contentDescription = increaseLabel }
                    .testTag(tags.plus),
        ) { Text("+") }
    }
}
