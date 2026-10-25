package com.learnrun.feature.foundation.watch

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.feature.foundation.R

object WatchSettingsTestTags {
    const val SCREEN = "watch_settings"
    const val BACK = "watch_settings_back"
    const val STATUS = "watch_settings_status"
    const val CONNECT = "watch_settings_connect"
    const val DISCONNECT = "watch_settings_disconnect"
    const val INSTALL_APP = "watch_settings_install_app"
    const val WATCH_PERMISSION = "watch_settings_watch_permission"
    const val RECONNECT = "watch_settings_reconnect"
    const val HEART_RATE_VALUE = "watch_settings_heart_rate_value"
    const val WEIGHT_VALUE = "watch_settings_weight_value"
    const val HEALTH_CONNECT_GUIDE = "watch_settings_health_connect_guide"
    const val HEALTH_CONNECT_REQUEST = "watch_settings_health_connect_request"
    const val HEALTH_CONNECT_SETTINGS = "watch_settings_health_connect_settings"
}

/** phone의 Health Connect 읽기 권한 하나. Health Connect가 없거나 쓸 수 없으면 [UNAVAILABLE]이다. */
enum class HealthPermissionUi {
    GRANTED,
    DENIED,
    UNAVAILABLE,
}

/**
 * 설정의 워치 항목 상태(013 spec US1·US4-4·US5). [issue]는 013 `WatchConnection.resolve` 결과이고 null이면 연결됨이다.
 * Health Connect 권한은 연결 상태를 바꾸지 않고 아래 두 줄과 안내에만 쓴다(contracts/health-connect.md 1절).
 */
data class WatchSettingsUiState(
    val issue: WatchSetupIssue?,
    val healthConnectHeartRate: HealthPermissionUi,
    val healthConnectWeight: HealthPermissionUi,
) {
    val status: WatchStatus get() = issue?.status ?: WatchStatus.CONNECTED

    // 사용자가 연결을 시작했는지. 이때부터 해제 버튼과 Health Connect 권한 요청을 보여 준다.
    val linked: Boolean get() = issue !in UNLINKED

    private companion object {
        val UNLINKED = setOf(WatchSetupIssue.NO_WATCH, WatchSetupIssue.UNSUPPORTED_MODEL, WatchSetupIssue.NOT_LINKED)
    }
}

/** 화면에서 일어나는 조작. 실제 기기·OS 화면 이동은 app의 launcher가 맡는다. */
sealed interface WatchSettingsAction {
    data object Back : WatchSettingsAction

    data object Connect : WatchSettingsAction

    data object Disconnect : WatchSettingsAction

    // 워치 Play 스토어의 런런 앱 화면을 연다.
    data object InstallWatchApp : WatchSettingsAction

    // 워치에서 런런 앱을 열어 측정 권한을 묻는다.
    data object RequestWatchPermission : WatchSettingsAction

    // 끊긴 워치를 다시 확인한다(US5-1·US5-4). 워치를 켜거나 가까이 둔 뒤 누른다.
    data object Reconnect : WatchSettingsAction

    data object RequestHealthConnect : WatchSettingsAction

    // Health Connect 권한 화면, 없으면 설치 화면으로 간다.
    data object OpenHealthConnectSettings : WatchSettingsAction
}

/**
 * app NavHost의 설정 "워치" route가 그린다. 연결·해제는 ViewModel이, 나머지 이동은 [onPlatformAction]이 맡는다.
 * 워치 앱 설치·권한이나 Health Connect 권한 화면에서 돌아오면 다시 읽는다.
 */
@Composable
fun WatchSettingsRoute(
    controller: WatchSettingsController,
    onBack: () -> Unit,
    onPlatformAction: (WatchSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val viewModel = viewModel { WatchSettingsViewModel(controller) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose {}
    }
    state?.let {
        WatchSettingsScreen(
            state = it,
            onAction = { action ->
                when (action) {
                    WatchSettingsAction.Back -> onBack()
                    WatchSettingsAction.Connect -> viewModel.connect()
                    WatchSettingsAction.Disconnect -> viewModel.disconnect()
                    WatchSettingsAction.Reconnect -> viewModel.refresh()
                    else -> onPlatformAction(action)
                }
            },
            modifier = modifier,
        )
    }
}

/** 설정 > 연결(Figma 187:2). 아래 연결·해제 버튼은 스크롤과 상관없이 화면 하단에 둔다. */
@Composable
fun WatchSettingsScreen(
    state: WatchSettingsUiState,
    onAction: (WatchSettingsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(colors.surfaceTint, colors.screen, colors.surface)))
                .statusBarsPadding()
                .navigationBarsPadding()
                .testTag(WatchSettingsTestTags.SCREEN),
    ) {
        LearnRunTopBar(
            title = stringResource(R.string.watch_settings_title),
            onBack = { onAction(WatchSettingsAction.Back) },
            modifier = Modifier.padding(horizontal = spacing.xl, vertical = spacing.sm),
            backButtonModifier = Modifier.testTag(WatchSettingsTestTags.BACK),
        )
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.screenHorizontal, vertical = spacing.sm),
            verticalArrangement = Arrangement.spacedBy(spacing.section),
        ) {
            Box(modifier = Modifier.fillMaxWidth().padding(vertical = spacing.sm), contentAlignment = Alignment.Center) {
                Image(painter = painterResource(R.drawable.img_watch_off), contentDescription = null)
            }
            WatchStatusCard(state = state, onAction = onAction)
            if (state.status != WatchStatus.CONNECTED) ConnectStepsCard()
            HealthConnectCard(state = state, onAction = onAction)
        }
        BottomAction(
            state = state,
            onAction = onAction,
            modifier = Modifier.padding(horizontal = spacing.xl, vertical = spacing.lg),
        )
    }
}

@Composable
private fun WatchStatusCard(
    state: WatchSettingsUiState,
    onAction: (WatchSettingsAction) -> Unit,
) {
    val colors = LearnRunTheme.colors
    LearnRunCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.watch_settings_watch_title),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.watch_settings_watch_summary),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
            LearnRunTag(
                text = stringResource(state.status.label()),
                tone = state.status.tone(),
                modifier = Modifier.testTag(WatchSettingsTestTags.STATUS),
            )
        }
        state.issue?.guide()?.let { guide ->
            Text(text = stringResource(guide), style = LearnRunTheme.typography.bodySmall, color = colors.cautionText)
        }
        when (state.issue) {
            WatchSetupIssue.APP_NOT_INSTALLED -> {
                LearnRunSecondaryButton(
                    text = stringResource(R.string.watch_action_install),
                    onClick = { onAction(WatchSettingsAction.InstallWatchApp) },
                    modifier = Modifier.testTag(WatchSettingsTestTags.INSTALL_APP),
                )
            }

            WatchSetupIssue.EXERCISE_PERMISSION_DENIED -> {
                LearnRunSecondaryButton(
                    text = stringResource(R.string.watch_action_permission),
                    onClick = { onAction(WatchSettingsAction.RequestWatchPermission) },
                    modifier = Modifier.testTag(WatchSettingsTestTags.WATCH_PERMISSION),
                )
            }

            WatchSetupIssue.UNREACHABLE -> {
                LearnRunSecondaryButton(
                    text = stringResource(R.string.watch_action_reconnect),
                    onClick = { onAction(WatchSettingsAction.Reconnect) },
                    modifier = Modifier.testTag(WatchSettingsTestTags.RECONNECT),
                )
            }

            else -> {
                Unit
            }
        }
    }
}

@Composable
private fun ConnectStepsCard() {
    LearnRunCard {
        Text(
            text = stringResource(R.string.watch_steps_title),
            style = LearnRunTheme.typography.title,
            color = LearnRunTheme.colors.textPrimary,
        )
        STEPS.forEachIndexed { index, (title, body) ->
            if (index > 0) Divider()
            StepRow(number = index + 1, title = stringResource(title), body = stringResource(body))
        }
    }
}

private val STEPS =
    listOf(
        R.string.watch_step_install_title to R.string.watch_step_install_body,
        R.string.watch_step_permission_title to R.string.watch_step_permission_body,
        R.string.watch_step_health_title to R.string.watch_step_health_body,
    )

@Composable
private fun StepRow(
    number: Int,
    title: String,
    body: String,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = LearnRunTheme.spacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        Box(
            modifier =
                Modifier
                    .size(LearnRunTheme.sizes.stepBadge)
                    .background(colors.surfaceTint, LearnRunTheme.shapes.badge),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = number.toString(), style = LearnRunTheme.typography.numberSmall, color = colors.primaryText)
        }
        Column {
            Text(text = title, style = LearnRunTheme.typography.label, color = colors.textPrimary)
            Text(text = body, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
        }
    }
}

@Composable
private fun HealthConnectCard(
    state: WatchSettingsUiState,
    onAction: (WatchSettingsAction) -> Unit,
) {
    val heartRateBody = if (state.linked) R.string.health_connect_heart_rate_body else R.string.health_connect_heart_rate_body_unlinked
    LearnRunCard {
        PermissionRow(
            title = stringResource(R.string.health_connect_heart_rate),
            body = stringResource(heartRateBody),
            permission = state.healthConnectHeartRate,
            valueTag = WatchSettingsTestTags.HEART_RATE_VALUE,
        )
        Divider()
        PermissionRow(
            title = stringResource(R.string.health_connect_weight),
            body = stringResource(R.string.health_connect_weight_body),
            permission = state.healthConnectWeight,
            valueTag = WatchSettingsTestTags.WEIGHT_VALUE,
        )
        HealthConnectGuide(state = state, onAction = onAction)
    }
}

@Composable
private fun PermissionRow(
    title: String,
    body: String,
    permission: HealthPermissionUi,
    valueTag: String,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = LearnRunTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = LearnRunTheme.typography.body, color = colors.textPrimary)
            Text(text = body, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
        }
        val value = if (permission == HealthPermissionUi.GRANTED) R.string.health_connect_on else R.string.health_connect_off
        Text(
            text = stringResource(value),
            style = LearnRunTheme.typography.bodySmall,
            color = colors.textSecondary,
            modifier = Modifier.testTag(valueTag),
        )
    }
}

/**
 * Health Connect가 없으면 설치 안내, 연결을 시작한 뒤 권한이 없으면 무엇이 안 되는지와 요청·설정 이동을 보여 준다(US1-7, US4-4).
 * 연결 전에는 워치 연결 순서에서 함께 묻기 때문에 따로 안내하지 않는다.
 */
@Composable
private fun HealthConnectGuide(
    state: WatchSettingsUiState,
    onAction: (WatchSettingsAction) -> Unit,
) {
    val permissions = listOf(state.healthConnectHeartRate, state.healthConnectWeight)
    val guide =
        when {
            HealthPermissionUi.UNAVAILABLE in permissions -> R.string.health_connect_guide_unavailable
            !state.linked -> null
            state.healthConnectHeartRate == HealthPermissionUi.DENIED -> R.string.health_connect_guide_denied
            state.healthConnectWeight == HealthPermissionUi.DENIED -> R.string.health_connect_guide_weight_denied
            else -> null
        } ?: return
    Text(
        text = stringResource(guide),
        style = LearnRunTheme.typography.bodySmall,
        color = LearnRunTheme.colors.cautionText,
        modifier = Modifier.testTag(WatchSettingsTestTags.HEALTH_CONNECT_GUIDE),
    )
    if (guide != R.string.health_connect_guide_unavailable) {
        LearnRunSecondaryButton(
            text = stringResource(R.string.health_connect_action_request),
            onClick = { onAction(WatchSettingsAction.RequestHealthConnect) },
            modifier = Modifier.testTag(WatchSettingsTestTags.HEALTH_CONNECT_REQUEST),
        )
    }
    LearnRunSecondaryButton(
        text = stringResource(R.string.health_connect_action_settings),
        onClick = { onAction(WatchSettingsAction.OpenHealthConnectSettings) },
        modifier = Modifier.testTag(WatchSettingsTestTags.HEALTH_CONNECT_SETTINGS),
    )
}

@Composable
private fun BottomAction(
    state: WatchSettingsUiState,
    onAction: (WatchSettingsAction) -> Unit,
    modifier: Modifier,
) {
    if (state.linked) {
        LearnRunSecondaryButton(
            text = stringResource(R.string.watch_action_disconnect),
            onClick = { onAction(WatchSettingsAction.Disconnect) },
            modifier = modifier.testTag(WatchSettingsTestTags.DISCONNECT),
        )
    } else {
        // 워치가 없거나 지원하지 않는 모델이면 잠근다(US1-4·5).
        LearnRunPrimaryButton(
            text = stringResource(R.string.watch_action_connect),
            onClick = { onAction(WatchSettingsAction.Connect) },
            enabled = state.issue == WatchSetupIssue.NOT_LINKED,
            leadingIcon = painterResource(R.drawable.ic_lucide_watch),
            modifier = modifier.testTag(WatchSettingsTestTags.CONNECT),
        )
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(color = LearnRunTheme.colors.surfaceSunken)
}

@StringRes
private fun WatchStatus.label(): Int =
    when (this) {
        WatchStatus.CONNECTED -> R.string.watch_status_connected
        WatchStatus.NO_PERMISSION -> R.string.watch_status_no_permission
        WatchStatus.DISCONNECTED -> R.string.watch_status_disconnected
        WatchStatus.NOT_PAIRED -> R.string.watch_status_not_paired
    }

private fun WatchStatus.tone(): LearnRunTagTone =
    when (this) {
        WatchStatus.CONNECTED -> LearnRunTagTone.SUCCESS
        WatchStatus.NO_PERMISSION, WatchStatus.DISCONNECTED -> LearnRunTagTone.WARNING
        WatchStatus.NOT_PAIRED -> LearnRunTagTone.NEUTRAL
    }

@StringRes
private fun WatchSetupIssue.guide(): Int? =
    when (this) {
        WatchSetupIssue.NO_WATCH -> R.string.watch_guide_no_watch
        WatchSetupIssue.UNSUPPORTED_MODEL -> R.string.watch_guide_unsupported
        WatchSetupIssue.NOT_LINKED -> null
        WatchSetupIssue.APP_NOT_INSTALLED -> R.string.watch_guide_app_not_installed
        WatchSetupIssue.UNREACHABLE -> R.string.watch_guide_unreachable
        WatchSetupIssue.EXERCISE_PERMISSION_DENIED -> R.string.watch_guide_exercise_permission
    }
