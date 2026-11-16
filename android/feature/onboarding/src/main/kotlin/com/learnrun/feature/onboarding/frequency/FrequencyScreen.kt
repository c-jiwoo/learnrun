package com.learnrun.feature.onboarding.frequency

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSquareKey
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingFrame
import com.learnrun.feature.onboarding.OnboardingHeading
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

/** "일주일에 몇 회 달릴까요?" 단계(T050). 저장을 마치면 [onNext]로 알림 단계로 넘어간다. */
@Composable
fun FrequencyRoute(
    viewModel: FrequencyViewModel,
    onNext: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.savedSteps.collect { if (it == OnboardingStep.WEEKLY_FREQUENCY) onNext() }
    }
    FrequencyScreen(
        state = state,
        onDecrease = viewModel::decrease,
        onIncrease = viewModel::increase,
        onNext = viewModel::submit,
        onBack = onBack,
    )
}

@Composable
fun FrequencyScreen(
    state: FrequencyUiState,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    OnboardingFrame(
        step = OnboardingStep.WEEKLY_FREQUENCY,
        scene = FirstRunScene.FREQUENCY,
        modifier = modifier,
        onBack = onBack,
        bottomBar = { OnboardingNextButton(enabled = state.loaded && !state.saving, tag = FrequencyTestTags.NEXT, onClick = onNext) },
        // 제목과 카드만 남은 화면이라 카드를 제목 아래 남는 공간 가운데에 둔다. 카드 아래가 다음 키까지 크게 비지 않게 한다.
        centered = {
            // 범위 안내는 두지 않는다(끝에 닿으면 −/+ 키가 막힌다). 숫자가 카드 가운데 오게 위아래 여백을 같게 둔다.
            FrequencyCard(state, onDecrease, onIncrease)
            if (state.saveFailed) {
                OnboardingNotice(stringResource(R.string.onboarding_save_failed))
            }
        },
    ) {
        OnboardingHeading(title = stringResource(R.string.onboarding_frequency_title), modifier = Modifier.enterUp())
    }
}

/** 주간 빈도 −/+ 카드. */
@Composable
private fun FrequencyCard(
    state: FrequencyUiState,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth().enterUp(delayMillis = LearnRunTheme.motion.staggerMillis),
        contentPadding = PaddingValues(horizontal = spacing.cardPadding, vertical = spacing.xxl),
    ) {
        FrequencyStepper(
            count = state.count,
            canDecrease = state.canDecrease,
            canIncrease = state.canIncrease,
            onDecrease = onDecrease,
            onIncrease = onIncrease,
            tags = FrequencyTestTags.stepper,
            unit = stringResource(R.string.onboarding_frequency_times),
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
    unit: String? = null,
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
        val spec = LearnRunTheme.motion.medium
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
            // 숫자가 바뀌면 늘릴 때는 위로, 줄일 때는 아래로 밀며 바꾼다.
            AnimatedContent(
                targetState = count,
                transitionSpec = {
                    val direction = if (targetState > initialState) 1 else -1
                    (slideInVertically(spec.tween()) { it * direction } + fadeIn(spec.tween())) togetherWith
                        (slideOutVertically(spec.tween()) { -it * direction } + fadeOut(spec.tween()))
                },
                label = "frequencyCount",
            ) { value ->
                Text(
                    text = value.toString(),
                    style = LearnRunTheme.typography.numberHero,
                    color = LearnRunTheme.colors.textPrimary,
                    modifier = Modifier.testTag(tags.count),
                )
            }
            if (unit != null) {
                Text(
                    text = unit,
                    style = LearnRunTheme.typography.headline,
                    color = LearnRunTheme.colors.textPrimary,
                    modifier = Modifier.padding(bottom = LearnRunTheme.spacing.xs),
                )
            }
        }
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
    LearnRunTheme {
        FrequencyScreen(
            FrequencyUiState(loaded = true, count = 3),
            onDecrease = {},
            onIncrease = {},
            onNext = {},
            onBack = {},
        )
    }
}
