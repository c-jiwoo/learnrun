package com.learnrun.feature.foundation.permission

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.FirstRunHeading
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.feature.foundation.R
import com.learnrun.core.designsystem.R as DesignR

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
    val colors = LearnRunTheme.colors
    when (step) {
        PermissionFlowStep.EXPLAIN -> {
            FirstRunScaffold(
                scene = FirstRunScene.PERMISSION,
                modifier = modifier,
                bottomBar = {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.permission_continue),
                        onClick = onContinue,
                        modifier = Modifier.testTag(PermissionTestTags.CONTINUE),
                    )
                },
            ) {
                Heading(R.string.permission_explain_title, R.string.permission_explain_message)
                Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
                    Usage(
                        DesignR.drawable.ic_lucide_map_pin,
                        colors.tileBlue,
                        R.string.permission_location_title,
                        R.string.permission_location_body,
                    )
                    Usage(
                        DesignR.drawable.ic_lucide_activity,
                        colors.tileGreen,
                        R.string.permission_activity_title,
                        R.string.permission_activity_body,
                    )
                    Usage(
                        DesignR.drawable.ic_lucide_bell,
                        colors.tileViolet,
                        R.string.permission_notification_title,
                        R.string.permission_notification_body,
                    )
                }
            }
        }

        PermissionFlowStep.BACKGROUND_LOCATION -> {
            FirstRunScaffold(
                scene = FirstRunScene.PERMISSION,
                modifier = modifier,
                bottomBar = {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.permission_background_confirm),
                        onClick = onBackgroundConfirm,
                        modifier = Modifier.testTag(PermissionTestTags.BACKGROUND_CONFIRM),
                    )
                    LearnRunTextLink(
                        text = stringResource(R.string.permission_background_skip),
                        onClick = onSkipBackground,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag(PermissionTestTags.BACKGROUND_SKIP),
                    )
                },
            ) {
                Heading(R.string.permission_background_title, R.string.permission_background_body)
            }
        }

        PermissionFlowStep.LOCATION_DENIED -> {
            FirstRunScaffold(
                scene = FirstRunScene.PERMISSION,
                modifier = modifier,
                bottomBar = {
                    Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
                        LearnRunKeycapButton(
                            text = stringResource(R.string.permission_retry_location),
                            onClick = onRetryLocation,
                            modifier = Modifier.testTag(PermissionTestTags.RETRY_LOCATION),
                        )
                        LearnRunKeycapButton(
                            text = stringResource(R.string.permission_open_settings),
                            onClick = onOpenSettings,
                            style = LearnRunKeycapStyle.SECONDARY,
                            modifier = Modifier.testTag(PermissionTestTags.OPEN_SETTINGS),
                        )
                    }
                    LearnRunTextLink(
                        text = stringResource(R.string.permission_next),
                        onClick = onNextFromDenied,
                        color = colors.textSecondary,
                        modifier = Modifier.testTag(PermissionTestTags.NEXT),
                    )
                },
            ) {
                Heading(R.string.permission_location_denied_title, R.string.permission_location_denied_body)
            }
        }

        // 배터리 안내로 넘어가는 중이라 그릴 것이 없다.
        PermissionFlowStep.BATTERY_GUIDE -> {
            Box(modifier.fillMaxSize())
        }
    }
}

@Composable
private fun Heading(
    @StringRes title: Int,
    @StringRes message: Int,
) {
    FirstRunHeading(title = stringResource(title), message = stringResource(message))
}

/** 권한 하나: 아이콘 타일, 이름, 쓰는 곳. */
@Composable
private fun Usage(
    @DrawableRes icon: Int,
    tile: IconTileColors,
    @StringRes title: Int,
    @StringRes body: Int,
) {
    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(LearnRunTheme.spacing.section)) {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section)) {
            LearnRunIconTile(icon = icon, colors = tile)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                Text(text = stringResource(title), style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
                Text(text = stringResource(body), style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textStrong)
            }
        }
    }
}

@Preview(name = "권한 안내", widthDp = 390, heightDp = 900)
@Composable
private fun PermissionExplainPreview() {
    LearnRunTheme { PermissionFlowScreen(PermissionFlowStep.EXPLAIN, {}, {}, {}, {}, {}, {}) }
}

@Preview(name = "위치 거부", widthDp = 390, heightDp = 844)
@Composable
private fun PermissionDeniedPreview() {
    LearnRunTheme { PermissionFlowScreen(PermissionFlowStep.LOCATION_DENIED, {}, {}, {}, {}, {}, {}) }
}
