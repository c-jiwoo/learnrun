package com.learnrun.feature.onboarding.experience

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunChoiceRow
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.diorama.MiniIslandTile
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingFrame
import com.learnrun.feature.onboarding.OnboardingHeading
import com.learnrun.feature.onboarding.OnboardingNextButton
import com.learnrun.feature.onboarding.OnboardingNotice
import com.learnrun.feature.onboarding.R

object ExperienceTestTags {
    const val NEXT = "onboarding_experience_next"
    const val MISSING = "onboarding_experience_missing"

    fun option(experience: Experience) = "onboarding_experience_${experience.name}"
}

/** "달려 본 적 있어요?" 단계(T028). 저장을 마치면 [onNext]로 맞춤 질문으로 넘어간다. */
@Composable
fun ExperienceRoute(
    viewModel: ExperienceViewModel,
    onNext: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.savedSteps.collect { if (it == OnboardingStep.EXPERIENCE) onNext() }
    }
    ExperienceScreen(state = state, onSelect = viewModel::selectExperience, onNext = viewModel::submitExperience, onBack = onBack)
}

@Composable
fun ExperienceScreen(
    state: ExperienceUiState,
    onSelect: (Experience) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    OnboardingQuestion(
        step = OnboardingStep.EXPERIENCE,
        scene = FirstRunScene.EXPERIENCE,
        title = stringResource(R.string.onboarding_experience_title),
        message = stringResource(R.string.onboarding_experience_description),
        missing = state.missing,
        missingTag = ExperienceTestTags.MISSING,
        saveFailed = state.saveFailed,
        enabled = state.loaded && !state.saving,
        nextTag = ExperienceTestTags.NEXT,
        onNext = onNext,
        modifier = modifier,
        onBack = onBack,
        optionGap = LearnRunTheme.spacing.section,
        // 설명이 달린 큰 옵션 카드는 제목 바로 아래(간격 lg)에서 시작한다.
        roomyTop = false,
    ) {
        Experience.entries.forEach { experience ->
            LearnRunChoiceRow(
                title = stringResource(experience.label()),
                description = stringResource(experience.description()),
                selected = state.experience == experience,
                onClick = { onSelect(experience) },
                enabled = state.loaded,
                modifier = Modifier.testTag(ExperienceTestTags.option(experience)),
                leading = {
                    MiniIslandTile(
                        zone = experience.zone(),
                        modifier = Modifier.size(LearnRunTheme.sizes.choiceTile).clip(LearnRunTheme.shapes.key),
                    )
                },
            )
        }
    }
}

/**
 * 질문 하나와 하나만 고르는 옵션 목록, 안내, 다음 키. 경험·맞춤 질문 화면이 같이 쓴다. [enabled]가 아니면 다음을 누를 수 없다.
 * 맨 위에는 단계 [step]의 진행 막대와 디오라마 [scene]을 둔다.
 */
@Composable
internal fun OnboardingQuestion(
    step: OnboardingStep,
    scene: FirstRunScene,
    title: String,
    missing: Boolean,
    missingTag: String,
    saveFailed: Boolean,
    enabled: Boolean,
    nextTag: String,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    notice: String? = null,
    onBack: (() -> Unit)? = null,
    optionGap: Dp = LearnRunTheme.spacing.md,
    roomyTop: Boolean = true,
    options: @Composable ColumnScope.() -> Unit,
) {
    OnboardingFrame(
        step = step,
        scene = scene,
        modifier = modifier,
        onBack = onBack,
        bottomBar = { OnboardingNextButton(enabled = enabled, tag = nextTag, onClick = onNext) },
    ) {
        OnboardingHeading(title = title, message = message, modifier = Modifier.enterUp())
        Column(
            modifier =
                Modifier
                    .padding(top = if (roomyTop) LearnRunTheme.spacing.sm else Dp.Hairline)
                    .selectableGroup()
                    .enterUp(delayMillis = LearnRunTheme.motion.staggerMillis),
            verticalArrangement = Arrangement.spacedBy(optionGap),
            content = options,
        )
        if (missing) {
            OnboardingNotice(stringResource(R.string.onboarding_choose_one), Modifier.testTag(missingTag))
        }
        notice?.let { OnboardingNotice(it) }
        if (saveFailed) {
            OnboardingNotice(stringResource(R.string.onboarding_save_failed))
        }
    }
}

private fun Experience.label(): Int =
    when (this) {
        Experience.NEW -> R.string.onboarding_experience_new
        Experience.PAST -> R.string.onboarding_experience_past
        Experience.CURRENT -> R.string.onboarding_experience_current
    }

private fun Experience.description(): Int =
    when (this) {
        Experience.NEW -> R.string.onboarding_experience_new_description
        Experience.PAST -> R.string.onboarding_experience_past_description
        Experience.CURRENT -> R.string.onboarding_experience_current_description
    }

// 옵션 타일의 미니 섬 지형. 처음은 도시, 예전은 강변, 지금은 숲이다.
private fun Experience.zone(): Int =
    when (this) {
        Experience.NEW -> 0
        Experience.PAST -> 1
        Experience.CURRENT -> 2
    }

@Preview(name = "경험 · 처음 고름", widthDp = 390, heightDp = 844)
@Composable
private fun ExperienceScreenPreview() {
    LearnRunTheme {
        ExperienceScreen(
            ExperienceUiState(loaded = true, experience = Experience.NEW),
            onSelect = {},
            onNext = {},
            onBack = {},
        )
    }
}
