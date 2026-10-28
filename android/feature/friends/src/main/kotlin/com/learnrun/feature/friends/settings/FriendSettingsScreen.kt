package com.learnrun.feature.friends.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunListRow
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunToggle
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.friends.R
import com.learnrun.feature.friends.text

/** 설정 > 친구 route(T038·T058). 앱 복귀 때 알림 권한·채널 상태를 다시 읽는다. */
@Composable
fun FriendSettingsRoute(
    viewModel: FriendSettingsViewModel,
    onBack: () -> Unit,
    onOpenBlocks: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.resume() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { Toast.makeText(context, context.text(it), Toast.LENGTH_SHORT).show() }
    }
    FriendSettingsScreen(
        state = state,
        onSharePublicChange = viewModel::setSharePublic,
        onReceiveChange = viewModel::setReceive,
        onOpenNotificationSettings = { context.openAppNotificationSettings() },
        onReissueCode = viewModel::reissueCode,
        onOpenBlocks = onOpenBlocks,
        onBack = onBack,
        modifier = modifier,
    )
}

/** 두 알림 토글(수신 항목 옆 권한 안내), 차단 목록 진입, "친구 코드 다시 만들기"(확인 dialog). */
@Composable
fun FriendSettingsScreen(
    state: FriendSettingsState,
    onSharePublicChange: (Boolean) -> Unit,
    onReceiveChange: (Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onReissueCode: () -> Unit,
    onOpenBlocks: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmReissue by remember { mutableStateOf(false) }
    Column(modifier = modifier.fillMaxSize()) {
        LearnRunTopBar(title = stringResource(R.string.friends_settings_title), onBack = onBack)
        Column(
            modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        ) {
            LearnRunToggle(
                label = stringResource(R.string.friends_settings_share_run),
                checked = state.sharePublic,
                onCheckedChange = onSharePublicChange,
                modifier = Modifier.testTag(FriendSettingsTestTags.SHARE),
            )
            Text(
                text = stringResource(R.string.friends_settings_share_run_body),
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
            )
            LearnRunToggle(
                label = stringResource(R.string.friends_settings_receive),
                checked = state.receive,
                onCheckedChange = onReceiveChange,
                modifier = Modifier.testTag(FriendSettingsTestTags.RECEIVE),
            )
            if (state.receiveBlocked) {
                Text(
                    text = stringResource(R.string.friends_settings_receive_blocked),
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                    modifier = Modifier.testTag(FriendSettingsTestTags.BLOCKED),
                )
                LearnRunTextButton(text = stringResource(R.string.friends_settings_open_os), onClick = onOpenNotificationSettings)
            }
            LearnRunListRow(title = stringResource(R.string.friends_settings_blocks), onClick = onOpenBlocks)
            LearnRunListRow(title = stringResource(R.string.friends_settings_reissue), onClick = { confirmReissue = true })
        }
    }
    if (confirmReissue) {
        LearnRunConfirmDialog(
            title = stringResource(R.string.friends_reissue_title),
            message = stringResource(R.string.friends_reissue_message),
            confirmText = stringResource(R.string.friends_reissue_confirm),
            dismissText = stringResource(R.string.friends_cancel),
            onConfirm = {
                confirmReissue = false
                onReissueCode()
            },
            onDismiss = { confirmReissue = false },
        )
    }
}

object FriendSettingsTestTags {
    const val SHARE = "friends_settings_share"
    const val RECEIVE = "friends_settings_receive"
    const val BLOCKED = "friends_settings_receive_blocked"
}

private fun Context.openAppNotificationSettings() {
    startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
