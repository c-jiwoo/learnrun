package com.learnrun.feature.foundation.battery

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.FirstRunHeading
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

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
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    FirstRunScaffold(
        scene = FirstRunScene.BATTERY,
        modifier = modifier,
        bottomBar = {
            LearnRunKeycapButton(
                text = stringResource(R.string.battery_guide_done),
                onClick = onDone,
                enabled = !finishing,
                modifier = Modifier.testTag(BatteryGuideTestTags.DONE),
            )
            LearnRunTextLink(
                text = stringResource(R.string.battery_guide_skip),
                onClick = onSkip,
                enabled = !finishing,
                color = colors.textSecondary,
                modifier = Modifier.testTag(BatteryGuideTestTags.SKIP),
            )
        },
    ) {
        FirstRunHeading(title = stringResource(R.string.battery_guide_title), message = stringResource(R.string.battery_guide_reason))
        LearnRunCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(spacing.section)) {
                Text(text = stringResource(R.string.battery_guide_steps), style = LearnRunTheme.typography.body, color = colors.textPrimary)
                LearnRunKeycapButton(
                    text = stringResource(R.string.battery_guide_open_settings),
                    onClick = onOpenBatterySettings,
                    style = LearnRunKeycapStyle.SECONDARY,
                    leadingIcon = DesignR.drawable.ic_lucide_external_link,
                    modifier = Modifier.testTag(BatteryGuideTestTags.OPEN_BATTERY_SETTINGS),
                )
                if (settingsUnavailable) {
                    Text(
                        text = stringResource(R.string.battery_guide_settings_unavailable),
                        style = LearnRunTheme.typography.bodySmall,
                        color = colors.cautionText,
                        modifier = Modifier.testTag(BatteryGuideTestTags.SETTINGS_UNAVAILABLE),
                    )
                }
            }
        }
        if (samsung) {
            Column(
                verticalArrangement = Arrangement.spacedBy(spacing.md),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(LearnRunTheme.shapes.inset)
                        .background(colors.surfaceTint)
                        .padding(spacing.section)
                        .testTag(BatteryGuideTestTags.SAMSUNG),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_smartphone),
                        contentDescription = null,
                        tint = colors.primaryText,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon),
                    )
                    Text(
                        text = stringResource(R.string.battery_guide_samsung_title),
                        style = LearnRunTheme.typography.label,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = stringResource(R.string.battery_guide_samsung_steps),
                    style = LearnRunTheme.typography.bodySmall,
                    color = colors.textStrong,
                )
                LearnRunKeycapButton(
                    text = stringResource(R.string.battery_guide_open_app_details),
                    onClick = onOpenAppDetails,
                    style = LearnRunKeycapStyle.SECONDARY,
                    modifier = Modifier.testTag(BatteryGuideTestTags.OPEN_APP_DETAILS),
                )
            }
        }
    }
}

@Preview(name = "삼성 · 설정 못 엶", widthDp = 390, heightDp = 1100)
@Composable
private fun BatteryGuideScreenPreview() {
    LearnRunTheme {
        BatteryGuideScreen(
            samsung = true,
            finishing = false,
            settingsUnavailable = true,
            onOpenBatterySettings = {},
            onOpenAppDetails = {},
            onDone = {},
            onSkip = {},
        )
    }
}
