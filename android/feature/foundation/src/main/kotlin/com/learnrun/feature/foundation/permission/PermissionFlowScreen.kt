package com.learnrun.feature.foundation.permission

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.feature.foundation.R

object PermissionTestTags {
    const val CONTINUE = "permission_continue"
    const val BACKGROUND_CONFIRM = "permission_background_confirm"
    const val BACKGROUND_SKIP = "permission_background_skip"
    const val RETRY_LOCATION = "permission_retry_location"
    const val OPEN_SETTINGS = "permission_open_settings"
    const val NEXT = "permission_next"
}

/** app NavHost가 부르는 진입점. 권한 흐름을 마치면 [onFinished]로 배터리 안내(US3)로 보낸다. */
@Composable
fun PermissionFlowRoute(
    provider: PermissionStateProvider,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PermissionFlowRoute(
        viewModel = viewModel { PermissionFlowViewModel(provider) },
        onFinished = onFinished,
        modifier = modifier,
    )
}

@Composable
fun PermissionFlowRoute(
    viewModel: PermissionFlowViewModel,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    launcherFactory: @Composable (PermissionActionResult) -> PermissionActionLauncher = { rememberPermissionActionLauncher(it) },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val launcher by rememberUpdatedState(launcherFactory(viewModel::onActionResult))
    val currentOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(viewModel) { viewModel.launches.collect { launcher.launch(it) } }
    LaunchedEffect(state.step) { if (state.step == PermissionFlowStep.BATTERY_GUIDE) currentOnFinished() }

    PermissionFlowScreen(
        step = state.step,
        onContinue = viewModel::onContinue,
        onBackgroundConfirm = viewModel::onBackgroundConfirm,
        onSkipBackground = viewModel::onSkipBackground,
        onRetryLocation = viewModel::onRetryLocation,
        onOpenSettings = viewModel::onOpenSettings,
        onNextFromDenied = viewModel::onNextFromDenied,
        modifier = modifier,
    )
}

@Composable
fun PermissionFlowScreen(
    step: PermissionFlowStep,
    onContinue: () -> Unit,
    onBackgroundConfirm: () -> Unit,
    onSkipBackground: () -> Unit,
    onRetryLocation: () -> Unit,
    onOpenSettings: () -> Unit,
    onNextFromDenied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (step) {
            PermissionFlowStep.EXPLAIN -> {
                Title(R.string.permission_explain_title)
                Body(R.string.permission_explain_message)
                Usage(R.string.permission_location_title, R.string.permission_location_body)
                Usage(R.string.permission_activity_title, R.string.permission_activity_body)
                Usage(R.string.permission_notification_title, R.string.permission_notification_body)
                LearnRunPrimaryButton(
                    text = stringResource(R.string.permission_continue),
                    onClick = onContinue,
                    modifier = Modifier.testTag(PermissionTestTags.CONTINUE),
                )
            }

            PermissionFlowStep.BACKGROUND_LOCATION -> {
                Title(R.string.permission_background_title)
                Body(R.string.permission_background_body)
                LearnRunPrimaryButton(
                    text = stringResource(R.string.permission_background_confirm),
                    onClick = onBackgroundConfirm,
                    modifier = Modifier.testTag(PermissionTestTags.BACKGROUND_CONFIRM),
                )
                LearnRunTextButton(
                    text = stringResource(R.string.permission_background_skip),
                    onClick = onSkipBackground,
                    modifier = Modifier.testTag(PermissionTestTags.BACKGROUND_SKIP),
                )
            }

            PermissionFlowStep.LOCATION_DENIED -> {
                Title(R.string.permission_location_denied_title)
                Body(R.string.permission_location_denied_body)
                LearnRunPrimaryButton(
                    text = stringResource(R.string.permission_retry_location),
                    onClick = onRetryLocation,
                    modifier = Modifier.testTag(PermissionTestTags.RETRY_LOCATION),
                )
                LearnRunSecondaryButton(
                    text = stringResource(R.string.permission_open_settings),
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag(PermissionTestTags.OPEN_SETTINGS),
                )
                LearnRunTextButton(
                    text = stringResource(R.string.permission_next),
                    onClick = onNextFromDenied,
                    modifier = Modifier.testTag(PermissionTestTags.NEXT),
                )
            }

            // 배터리 안내로 넘어가는 중이라 그릴 것이 없다.
            PermissionFlowStep.BATTERY_GUIDE -> {
                Unit
            }
        }
    }
}

@Composable
private fun Title(
    @StringRes text: Int,
) {
    Text(text = stringResource(text), style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun Body(
    @StringRes text: Int,
) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Usage(
    @StringRes title: Int,
    @StringRes body: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = stringResource(title), style = MaterialTheme.typography.titleMedium)
        Body(body)
    }
}
