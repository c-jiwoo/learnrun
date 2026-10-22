package com.learnrun.feature.foundation.permission

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunKeycapStyle
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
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
import com.learnrun.core.designsystem.R as DesignR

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

    val spacing = LearnRunTheme.spacing
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        Text(
            text = stringResource(R.string.permission_settings_title),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = spacing.xs).semantics { heading() },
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
    val colors = LearnRunTheme.colors
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section)) {
        if (permission != null) {
            LearnRunSettingsCard {
                val (location, locationColor) =
                    when (permission.location) {
                        LocationPermission.ALWAYS -> R.string.permission_settings_location_always to colors.successText
                        LocationPermission.WHILE_IN_USE -> R.string.permission_settings_location_while_in_use to colors.warningText
                        LocationPermission.NONE -> R.string.permission_settings_location_none to colors.cautionText
                    }
                val locationNote =
                    when (permission.location) {
                        LocationPermission.ALWAYS -> null
                        LocationPermission.WHILE_IN_USE -> R.string.permission_settings_location_while_in_use_note
                        LocationPermission.NONE -> R.string.permission_location_denied_title
                    }
                StatusRow(
                    title = R.string.permission_location_title,
                    value = location,
                    valueColor = locationColor,
                    note = locationNote,
                    icon = DesignR.drawable.ic_lucide_map_pin,
                    tone = SettingsKeyTone.GREEN,
                    tag = PermissionSettingsTestTags.LOCATION,
                    divider = false,
                )
                if (permission.activityApplicable) {
                    StatusRow(
                        title = R.string.permission_activity_title,
                        value = permission.activity.label(),
                        valueColor = permission.activity.color(),
                        note = R.string.permission_settings_activity_denied_note.takeIf { permission.activity == GrantState.DENIED },
                        icon = DesignR.drawable.ic_lucide_activity,
                        tone = SettingsKeyTone.GREEN,
                        tag = PermissionSettingsTestTags.ACTIVITY,
                    )
                }
                StatusRow(
                    title = R.string.permission_notification_title,
                    value = permission.notification.label(),
                    valueColor = permission.notification.color(),
                    note = R.string.permission_settings_notification_denied_note.takeIf { permission.notification == GrantState.DENIED },
                    icon = DesignR.drawable.ic_lucide_bell,
                    tone = SettingsKeyTone.ORANGE,
                    tag = PermissionSettingsTestTags.NOTIFICATION,
                )
            }
        }
        LearnRunKeycapButton(
            text = stringResource(R.string.permission_settings_open_os),
            onClick = onOpenSettings,
            style = LearnRunKeycapStyle.SECONDARY,
            modifier = Modifier.testTag(PermissionSettingsTestTags.OPEN_OS_SETTINGS),
        )
        LearnRunSettingsCard {
            LearnRunSettingsRow(
                title = stringResource(R.string.permission_settings_battery),
                titleBold = true,
                description = stringResource(R.string.permission_settings_battery_note),
                onClick = onOpenBatteryGuide,
                leading = { SettingsKey(icon = DesignR.drawable.ic_lucide_battery, tone = SettingsKeyTone.GREEN) },
                modifier = Modifier.testTag(PermissionSettingsTestTags.BATTERY_GUIDE),
            )
        }
    }
}

@StringRes
private fun GrantState.label(): Int =
    when (this) {
        GrantState.GRANTED -> R.string.permission_settings_granted
        GrantState.DENIED -> R.string.permission_settings_denied
    }

@Composable
private fun GrantState.color(): Color =
    when (this) {
        GrantState.GRANTED -> LearnRunTheme.colors.successText
        GrantState.DENIED -> LearnRunTheme.colors.cautionText
    }

@Composable
private fun StatusRow(
    @StringRes title: Int,
    @StringRes value: Int,
    valueColor: Color,
    @StringRes note: Int?,
    @DrawableRes icon: Int,
    tone: SettingsKeyTone,
    tag: String,
    divider: Boolean = true,
) {
    LearnRunSettingsRow(
        title = stringResource(title),
        titleBold = true,
        description = note?.let { stringResource(it) },
        descriptionColor = LearnRunTheme.colors.cautionText,
        value = stringResource(value),
        valueColor = valueColor,
        divider = divider,
        leading = { SettingsKey(icon = icon, tone = tone) },
        modifier = Modifier.testTag(tag),
    )
}
