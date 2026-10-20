package com.learnrun.feature.onboarding.experience

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingDimens
import com.learnrun.feature.onboarding.OnboardingOption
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
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.savedSteps.collect { if (it == OnboardingStep.EXPERIENCE) onNext() }
    }
    ExperienceScreen(state = state, onSelect = viewModel::selectExperience, onNext = viewModel::submitExperience)
}

@Composable
fun ExperienceScreen(
    state: ExperienceUiState,
    onSelect: (Experience) -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OnboardingQuestion(
        title = stringResource(R.string.onboarding_experience_title),
        missing = state.missing,
        missingTag = ExperienceTestTags.MISSING,
        saveFailed = state.saveFailed,
        enabled = state.loaded && !state.saving,
        nextTag = ExperienceTestTags.NEXT,
        onNext = onNext,
        modifier = modifier,
    ) {
        Experience.entries.forEach { experience ->
            OnboardingOption(
                text = stringResource(experience.label()),
                selected = state.experience == experience,
                onClick = { onSelect(experience) },
                enabled = state.loaded,
                modifier = Modifier.testTag(ExperienceTestTags.option(experience)),
            )
        }
    }
}

/** 질문 하나와 하나만 고르는 옵션 목록, 안내, 다음 버튼. 경험·맞춤 질문 화면이 같이 쓴다. [enabled]가 아니면 다음을 누를 수 없다. */
@Composable
internal fun OnboardingQuestion(
    title: String,
    missing: Boolean,
    missingTag: String,
    saveFailed: Boolean,
    enabled: Boolean,
    nextTag: String,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    notice: String? = null,
    options: @Composable () -> Unit,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(OnboardingDimens.screenPadding),
        verticalArrangement = Arrangement.spacedBy(OnboardingDimens.sectionGap),
    ) {
        Text(text = title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold))
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(OnboardingDimens.itemGap),
        ) { options() }
        if (missing) {
            Text(
                text = stringResource(R.string.onboarding_choose_one),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag(missingTag),
            )
        }
        notice?.let {
            Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (saveFailed) {
            Text(
                text = stringResource(R.string.onboarding_save_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.onboarding_next),
            onClick = onNext,
            enabled = enabled,
            modifier = Modifier.testTag(nextTag),
        )
    }
}

private fun Experience.label(): Int =
    when (this) {
        Experience.NEW -> R.string.onboarding_experience_new
        Experience.PAST -> R.string.onboarding_experience_past
        Experience.CURRENT -> R.string.onboarding_experience_current
    }
