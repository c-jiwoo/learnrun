package com.learnrun.feature.onboarding.frequency

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunSquareKey
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.onboarding.OnboardingRules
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

/** "일주일에 몇 번 달릴까요?" 단계(T050). 저장을 마치면 [onNext]로 알림 단계로 넘어간다. */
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
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val range = OnboardingRules.WEEKLY_FREQUENCY
    OnboardingFrame(
        step = OnboardingStep.WEEKLY_FREQUENCY,
        scene = FirstRunScene.FREQUENCY,
        modifier = modifier,
        onBack = onBack,
        bottomBar = { OnboardingNextButton(enabled = state.loaded && !state.saving, tag = FrequencyTestTags.NEXT, onClick = onNext) },
    ) {
        OnboardingHeading(
            title = stringResource(R.string.onboarding_frequency_title),
            message = stringResource(R.string.onboarding_frequency_description),
            modifier = Modifier.enterUp(),
        )
        LearnRunCard(
            Modifier.padding(top = spacing.lg).fillMaxWidth().enterUp(delayMillis = LearnRunTheme.motion.staggerMillis),
            contentPadding =
                PaddingValues(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.xxl, bottom = spacing.cardPadding),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
                FrequencyStepper(
                    count = state.count,
                    canDecrease = state.canDecrease,
                    canIncrease = state.canIncrease,
                    onDecrease = onDecrease,
                    onIncrease = onIncrease,
                    tags = FrequencyTestTags.stepper,
                    unit = stringResource(R.string.onboarding_frequency_times),
                )
                // 고를 수 있는 범위 눈금. 숫자는 −/+로만 바꾸고 눈금은 보여 주기만 한다.
                Row(
                    modifier = Modifier.fillMaxWidth().clearAndSetSemantics {},
                    horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                ) {
                    range.forEach { n ->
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
                    text = stringResource(R.string.onboarding_frequency_range, range.first, range.last),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
        }
        FlagsNote(count = state.count, modifier = Modifier.enterUp(delayMillis = LearnRunTheme.motion.staggerMillis * 2))
        if (state.saveFailed) {
            OnboardingNotice(stringResource(R.string.onboarding_save_failed))
        }
    }
}

/** 주간 빈도만큼 이번 주 깃발을 모은다는 안내 카드(Figma 209). 요일은 정하지 않는다. */
@Composable
private fun FlagsNote(
    count: Int,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.section)) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
                LearnRunSoftIconTile(
                    icon = DesignR.drawable.ic_lucide_flag,
                    background = colors.cautionBackground,
                    lip = colors.cautionLip,
                    tint = colors.danger.end,
                )
                Text(
                    text = stringResource(R.string.onboarding_frequency_flags_title, count),
                    style = LearnRunTheme.typography.label,
                    color = colors.textPrimary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(DesignR.drawable.ic_lucide_flag),
                    contentDescription = null,
                    tint = colors.primaryText,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                )
                Text(
                    text = stringResource(R.string.onboarding_frequency_flags_body),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textStrong,
                )
            }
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
