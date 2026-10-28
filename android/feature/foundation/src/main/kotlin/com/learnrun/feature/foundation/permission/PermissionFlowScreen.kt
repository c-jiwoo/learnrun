package com.learnrun.feature.foundation.permission

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunIconTile
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunRequirementTag
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.StaggeredColumn
import com.learnrun.core.designsystem.component.diorama.FirstRunHeading
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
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
    onBack: (() -> Unit)? = null,
) {
    PermissionFlowRoute(
        viewModel = viewModel { PermissionFlowViewModel(provider) },
        onFinished = onFinished,
        modifier = modifier,
        onBack = onBack,
    )
}

@Composable
fun PermissionFlowRoute(
    viewModel: PermissionFlowViewModel,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
    launcherFactory: @Composable (PermissionActionResult) -> PermissionActionLauncher = { rememberPermissionActionLauncher(it) },
    onBack: (() -> Unit)? = null,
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
        onBack = onBack,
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
    onBack: (() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val topBar = readyTopBar(index = 0, onBack = onBack)
    when (step) {
        PermissionFlowStep.EXPLAIN -> {
            FirstRunScaffold(
                scene = FirstRunScene.PERMISSION,
                modifier = modifier,
                topBar = topBar,
                bottomBar = {
                    LearnRunKeycapButton(
                        text = stringResource(R.string.permission_continue),
                        onClick = onContinue,
                        modifier = Modifier.testTag(PermissionTestTags.CONTINUE),
                    )
                },
            ) {
                Heading(R.string.permission_explain_title, R.string.permission_explain_message, Modifier.enterUp())
                // 시안은 설명 바로 아래(간격 lg보다 조금 좁게)에서 카드를 시작한다.
                StaggeredColumn(
                    modifier = Modifier.offset(y = -LearnRunTheme.spacing.xxs),
                    verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs + LearnRunTheme.spacing.xs),
                    delayMillis = LearnRunTheme.motion.staggerMillis,
                ) {
                    Usage(
                        DesignR.drawable.ic_lucide_map_pin,
                        colors.tileBlue,
                        R.string.permission_location_title,
                        R.string.permission_location_body,
                        required = true,
                        footer = { LocationSteps() },
                    )
                    Usage(
                        DesignR.drawable.ic_lucide_activity,
                        colors.tileGreen,
                        R.string.permission_activity_title,
                        R.string.permission_activity_body,
                        required = true,
                    )
                    Usage(
                        DesignR.drawable.ic_lucide_bell,
                        colors.tileViolet,
                        R.string.permission_notification_title,
                        R.string.permission_notification_body,
                        required = false,
                    )
                }
            }
        }

        PermissionFlowStep.BACKGROUND_LOCATION -> {
            FirstRunScaffold(
                scene = FirstRunScene.PERMISSION,
                modifier = modifier,
                topBar = topBar,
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
                topBar = topBar,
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
    modifier: Modifier = Modifier,
) {
    FirstRunHeading(
        title = stringResource(title),
        message = stringResource(message),
        modifier = modifier,
        titleStyle = LearnRunTheme.typography.headlineLarge,
        messageStyle = LearnRunTheme.typography.bodySmall,
    )
}

/**
 * 출발 준비 머리: [onBack]이 있으면 왼쪽 뒤로 키, 오른쪽에 "출발 준비 n / 2"(권한, 배터리) 알약.
 * 배터리 안내도 같은 머리를 쓴다.
 */
internal fun readyTopBar(
    index: Int,
    onBack: (() -> Unit)?,
    showProgress: Boolean = true,
): @Composable RowScope.() -> Unit =
    {
        if (onBack != null) {
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_chevron_left,
                contentDescription = stringResource(R.string.permission_back),
                onClick = onBack,
            )
        }
        Spacer(Modifier.weight(1f))
        if (showProgress) {
            LearnRunTag(
                text = stringResource(R.string.permission_ready_progress, index + 1, READY_STEP_COUNT),
                // 시안은 알약을 뒤로 키 가운데보다 조금 위에 둔다.
                modifier = Modifier.align(Alignment.Top).padding(top = LearnRunTheme.spacing.xxs),
            )
        }
    }

// 출발 준비 단계: 권한, 배터리.
private const val READY_STEP_COUNT = 2

/** 권한 하나: 아이콘 타일, 이름과 필수·선택, 쓰는 곳. [footer]는 위치 권한의 두 단계 허용 칩처럼 본문 아래에 붙는다. */
@Composable
private fun Usage(
    @DrawableRes icon: Int,
    tile: IconTileColors,
    @StringRes title: Int,
    @StringRes body: Int,
    required: Boolean,
    footer: (@Composable () -> Unit)? = null,
) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth(),
        // 허용 단계 칩이 붙는 카드는 칩 아래 여백을 좁힌다.
        contentPadding =
            PaddingValues(
                start = spacing.section,
                end = spacing.section,
                top = spacing.md,
                bottom = if (footer != null) spacing.sm else spacing.section,
            ),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.section)) {
            LearnRunIconTile(icon = icon, colors = tile)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    // 카드 안 이름은 줄 높이를 좁혀 아이콘 타일 위쪽에 맞춘다.
                    Text(
                        text = stringResource(title),
                        style = LearnRunTheme.typography.title.copy(lineHeight = LearnRunTheme.typography.label.lineHeight),
                        color = LearnRunTheme.colors.textPrimary,
                    )
                    LearnRunRequirementTag(
                        text = stringResource(if (required) R.string.permission_required else R.string.permission_optional),
                        required = required,
                        compact = true,
                    )
                }
                Text(text = stringResource(body), style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textStrong)
                footer?.invoke()
            }
        }
    }
}

/** 위치 권한은 "앱 사용 중"을 먼저 받고 "항상 허용"으로 한 번 더 바꾼다. 두 단계를 칩과 화살표로 보여 준다. */
@Composable
private fun LocationSteps() {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier = Modifier.padding(top = spacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepChip(stringResource(R.string.permission_location_while_in_use), SolidColor(colors.surfaceTint), colors.primaryText)
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_chevron_right),
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
        StepChip(stringResource(R.string.permission_location_always), colors.primary.brush(), colors.onAccent)
    }
}

@Composable
private fun StepChip(
    text: String,
    background: Brush,
    content: Color,
) {
    Text(
        text = text,
        style = LearnRunTheme.typography.labelSmall,
        color = content,
        modifier =
            Modifier
                .clip(LearnRunTheme.shapes.pill)
                .background(background)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
    )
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
