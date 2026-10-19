package com.learnrun.feature.foundation.battery

import android.os.Build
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

object BatteryGuideTestTags {
    const val OPEN_BATTERY_SETTINGS = "battery_open_settings"
    const val SAMSUNG = "battery_samsung"
    const val OPEN_APP_DETAILS = "battery_open_app_details"
    const val DONE = "battery_done"
    const val SKIP = "battery_skip"
    const val SETTINGS_UNAVAILABLE = "battery_settings_unavailable"
}

/**
 * app NavHost가 부르는 진입점. 권한 흐름 다음(FR-006)과 설정 "기록이 끊겨요"(FR-011)에서 같이 쓴다.
 * 확인이나 "나중에"를 누르면 [onFinished]로 다음 단계(005 시작 화면) 또는 이전 화면으로 보낸다.
 */
@Composable
fun BatteryGuideRoute(
    provider: PermissionStateProvider,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    manufacturer: String = Build.MANUFACTURER,
) {
    BatteryGuideRoute(
        viewModel = viewModel { BatteryGuideViewModel(provider, manufacturer) },
        onFinished = onFinished,
        modifier = modifier,
    )
}

@Composable
fun BatteryGuideRoute(
    viewModel: BatteryGuideViewModel,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    launcherFactory: @Composable () -> BatterySettingsLauncher = { rememberBatterySettingsLauncher() },
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val launcher by rememberUpdatedState(launcherFactory())
    val currentOnFinished by rememberUpdatedState(onFinished)

    LaunchedEffect(viewModel) {
        viewModel.launches.collect { if (!launcher.launch(it)) viewModel.onSettingsUnavailable() }
    }
    LaunchedEffect(viewModel) { viewModel.finished.collect { currentOnFinished() } }

    BatteryGuideScreen(
        samsung = state.samsung,
        finishing = state.finishing,
        settingsUnavailable = state.settingsUnavailable,
        onOpenBatterySettings = viewModel::onOpenBatterySettings,
        onOpenAppDetails = viewModel::onOpenAppDetails,
        onDone = viewModel::onDone,
        onSkip = viewModel::onSkip,
        modifier = modifier,
    )
}

@Composable
fun BatteryGuideScreen(
    samsung: Boolean,
    finishing: Boolean,
    settingsUnavailable: Boolean,
    onOpenBatterySettings: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onDone: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(text = stringResource(R.string.battery_guide_title), style = MaterialTheme.typography.headlineSmall)
        Body(R.string.battery_guide_reason)
        Body(R.string.battery_guide_steps)
        LearnRunSecondaryButton(
            text = stringResource(R.string.battery_guide_open_settings),
            onClick = onOpenBatterySettings,
            modifier = Modifier.testTag(BatteryGuideTestTags.OPEN_BATTERY_SETTINGS),
        )
        if (settingsUnavailable) {
            Text(
                text = stringResource(R.string.battery_guide_settings_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag(BatteryGuideTestTags.SETTINGS_UNAVAILABLE),
            )
        }
        if (samsung) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.testTag(BatteryGuideTestTags.SAMSUNG),
            ) {
                Text(text = stringResource(R.string.battery_guide_samsung_title), style = MaterialTheme.typography.titleMedium)
                Body(R.string.battery_guide_samsung_steps)
                LearnRunSecondaryButton(
                    text = stringResource(R.string.battery_guide_open_app_details),
                    onClick = onOpenAppDetails,
                    modifier = Modifier.testTag(BatteryGuideTestTags.OPEN_APP_DETAILS),
                )
            }
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.battery_guide_done),
            onClick = onDone,
            enabled = !finishing,
            modifier = Modifier.testTag(BatteryGuideTestTags.DONE),
        )
        LearnRunTextButton(
            text = stringResource(R.string.battery_guide_skip),
            onClick = onSkip,
            enabled = !finishing,
            modifier = Modifier.testTag(BatteryGuideTestTags.SKIP),
        )
    }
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
