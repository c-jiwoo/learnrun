package com.learnrun.feature.onboarding.reminder

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.OnboardingDimens
import com.learnrun.feature.onboarding.R

/**
 * 알림 단계(T051). 화면은 012 [reminderContent]가 그리고, 002는 결과 저장과 완료 처리만 한다.
 * 완료를 저장하면 [onCompleted]로 앱에 다음 화면을 맡기고, 완료 조건에서 빠진 값이 있으면 [onMissingStep]으로 그 단계로 보낸다.
 */
@Composable
fun ReminderRoute(
    viewModel: ReminderStepViewModel,
    reminderContent: @Composable (onDone: () -> Unit, onSkip: () -> Unit) -> Unit,
    onCompleted: () -> Unit,
    onMissingStep: (OnboardingStep) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.completed.collect { onCompleted() }
    }
    LaunchedEffect(viewModel) {
        viewModel.backToStep.collect(onMissingStep)
    }
    Column(modifier = Modifier.fillMaxSize()) {
        if (state.failed) {
            Text(
                text = stringResource(R.string.onboarding_complete_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(OnboardingDimens.screenPadding),
            )
        }
        reminderContent(viewModel::onDone, viewModel::onSkip)
    }
}
