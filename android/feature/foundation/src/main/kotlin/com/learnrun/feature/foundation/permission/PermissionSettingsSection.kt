package com.learnrun.feature.foundation.permission

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ListItem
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.feature.foundation.R
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

object PermissionSettingsTestTags {
    const val LOCATION = "permission_settings_location"
    const val ACTIVITY = "permission_settings_activity"
    const val NOTIFICATION = "permission_settings_notification"
    const val OPEN_OS_SETTINGS = "permission_settings_open_os"
    const val BATTERY_GUIDE = "permission_settings_battery"
}

/** 설정 > 권한·기록 안정성 > 권한 상태(FR-009·FR-012). */
class PermissionSettingsViewModel(
    private val provider: PermissionStateProvider,
) : ViewModel() {
    val permission: StateFlow<PermissionState?> = provider.observe().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val launchRequests = Channel<PermissionAction>(Channel.BUFFERED)
    val launches: Flow<PermissionAction> = launchRequests.receiveAsFlow()

    fun onOpenSettings() {
        viewModelScope.launch { launchRequests.send(provider.openSettings()) }
    }

    /** OS 설정에서 돌아오면 다시 읽는다(FR-010). */
    fun onSettingsReturned() {
        viewModelScope.launch { provider.refresh() }
    }
}

@Composable
fun PermissionSettingsRoute(
    provider: PermissionStateProvider,
    onOpenBatteryGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PermissionSettingsRoute(
        viewModel = viewModel { PermissionSettingsViewModel(provider) },
        onOpenBatteryGuide = onOpenBatteryGuide,
        modifier = modifier,
    )
}

@Composable
fun PermissionSettingsRoute(
    viewModel: PermissionSettingsViewModel,
    onOpenBatteryGuide: () -> Unit,
    modifier: Modifier = Modifier,
    launcherFactory: @Composable (PermissionActionResult) -> PermissionActionLauncher = { rememberPermissionActionLauncher(it) },
) {
    val permission by viewModel.permission.collectAsStateWithLifecycle()
    val launcher by rememberUpdatedState(launcherFactory { _, _ -> viewModel.onSettingsReturned() })
    LaunchedEffect(viewModel) { viewModel.launches.collect { launcher.launch(it) } }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.permission_settings_title),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
        )
        PermissionSettingsSection(
            permission = permission,
            onOpenSettings = viewModel::onOpenSettings,
            onOpenBatteryGuide = onOpenBatteryGuide,
        )
    }
}

/**
 * 권한 상태 행과 "기록이 끊겨요"(배터리 안내 재진입, FR-011).
 * 비적용 동작 권한(API 28)은 행을 숨기고, 알림은 OS 버전과 관계없이 켜짐 여부를 보여 준다.
 */
@Composable
fun PermissionSettingsSection(
    permission: PermissionState?,
    onOpenSettings: () -> Unit,
    onOpenBatteryGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (permission != null) {
            val location =
                when (permission.location) {
                    LocationPermission.ALWAYS -> R.string.permission_settings_location_always
                    LocationPermission.WHILE_IN_USE -> R.string.permission_settings_location_while_in_use
                    LocationPermission.NONE -> R.string.permission_settings_location_none
                }
            val locationNote =
                when (permission.location) {
                    LocationPermission.ALWAYS -> null
                    LocationPermission.WHILE_IN_USE -> R.string.permission_settings_location_while_in_use_note
                    LocationPermission.NONE -> R.string.permission_location_denied_title
                }
            StatusRow(R.string.permission_location_title, location, locationNote, PermissionSettingsTestTags.LOCATION)
            if (permission.activityApplicable) {
                StatusRow(
                    title = R.string.permission_activity_title,
                    value = permission.activity.label(),
                    note = R.string.permission_settings_activity_denied_note.takeIf { permission.activity == GrantState.DENIED },
                    tag = PermissionSettingsTestTags.ACTIVITY,
                )
            }
            StatusRow(
                title = R.string.permission_notification_title,
                value = permission.notification.label(),
                note = R.string.permission_settings_notification_denied_note.takeIf { permission.notification == GrantState.DENIED },
                tag = PermissionSettingsTestTags.NOTIFICATION,
            )
        }
        LearnRunSecondaryButton(
            text = stringResource(R.string.permission_settings_open_os),
            onClick = onOpenSettings,
            modifier =
                Modifier
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .testTag(PermissionSettingsTestTags.OPEN_OS_SETTINGS),
        )
        ListItem(
            headlineContent = { Text(text = stringResource(R.string.permission_settings_battery)) },
            supportingContent = { Text(text = stringResource(R.string.permission_settings_battery_note)) },
            modifier =
                Modifier
                    .testTag(PermissionSettingsTestTags.BATTERY_GUIDE)
                    .clickable(onClick = onOpenBatteryGuide),
        )
    }
}

@StringRes
private fun GrantState.label(): Int =
    when (this) {
        GrantState.GRANTED -> R.string.permission_settings_granted
        GrantState.DENIED -> R.string.permission_settings_denied
    }

@Composable
private fun StatusRow(
    @StringRes title: Int,
    @StringRes value: Int,
    @StringRes note: Int?,
    tag: String,
) {
    ListItem(
        headlineContent = { Text(text = stringResource(title)) },
        supportingContent = note?.let { { Text(text = stringResource(it), color = MaterialTheme.colorScheme.error) } },
        trailingContent = { Text(text = stringResource(value)) },
        modifier = Modifier.testTag(tag),
    )
}
