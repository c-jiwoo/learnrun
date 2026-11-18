package com.learnrun.feature.engagement.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 설정 > 달리기 알림 route(T068). app 모듈이 hiltViewModel로 [viewModel]을 넘긴다.
 * 켤 때 API 33 이상이면 `POST_NOTIFICATIONS`를 묻고, 거절해도 켜짐은 저장한 채 권한 안내를 보인다(research R8).
 */
@Composable
fun NotificationSettingsRoute(
    viewModel: NotificationSettingsViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { viewModel.resume() }
    val requestPermissionOnEnable: (Boolean) -> Unit = { becameEnabled ->
        if (becameEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.resume() }

    NotificationSettingsScreen(
        // 켜짐에 필요한 예정·미리보기가 준비되면 시계·요일·스위치와 같은 프레임에 반영한다.
        state = state.copy(enabled = state.enabled && !state.activationPending),
        onEnabledChange = { enabled ->
            // 대기 중 스위치는 꺼져 보이므로 다시 누르면 진행 중인 켜기를 취소한다.
            requestPermissionOnEnable(viewModel.setEnabled(if (state.activationPending) false else enabled))
        },
        onTimeClick = { pickingTime = true },
        onDayToggle = { requestPermissionOnEnable(viewModel.toggleDay(it)) },
        onEveryDay = { requestPermissionOnEnable(viewModel.selectEveryDay()) },
        onOpenNotificationSettings = { context.openAppNotificationSettings() },
        onOpenExactAlarmSettings = { context.openExactAlarmSettings() },
        onBack = onBack,
        modifier = modifier,
    )
    if (pickingTime) {
        ReminderTimeSheet(
            initial = state.time,
            onConfirm = {
                pickingTime = false
                viewModel.setTime(it)
            },
            onDismiss = { pickingTime = false },
        )
    }
}

private fun Context.openAppNotificationSettings() {
    startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

// API 31 미만은 정확한 알람이 늘 허용이라 이 링크가 보이지 않는다.
private fun Context.openExactAlarmSettings() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    startActivity(
        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
