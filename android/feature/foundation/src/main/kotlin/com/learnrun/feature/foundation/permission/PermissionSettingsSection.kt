package com.learnrun.feature.foundation.permission

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.learnrun.core.designsystem.component.LearnRunCautionButton
import com.learnrun.core.designsystem.component.LearnRunPill
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsGroupHeader
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.diorama.PermBadge
import com.learnrun.core.designsystem.component.diorama.SettingsKey
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.feature.foundation.R
import com.learnrun.feature.foundation.battery.rememberBatteryOptimizationOff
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
    onBack: (() -> Unit)? = null,
) {
    PermissionSettingsRoute(
        viewModel = viewModel { PermissionSettingsViewModel(provider) },
        onOpenBatteryGuide = onOpenBatteryGuide,
        modifier = modifier,
        onBack = onBack,
    )
}

@Composable
fun PermissionSettingsRoute(
    viewModel: PermissionSettingsViewModel,
    onOpenBatteryGuide: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    launcherFactory: @Composable (PermissionActionResult) -> PermissionActionLauncher = { rememberPermissionActionLauncher(it) },
) {
    val permission by viewModel.permission.collectAsStateWithLifecycle()
    val launcher by rememberUpdatedState(launcherFactory { _, _ -> viewModel.onSettingsReturned() })
    LaunchedEffect(viewModel) { viewModel.launches.collect { launcher.launch(it) } }
    PermissionSettingsScreen(
        permission = permission,
        onBack = onBack,
        onOpenSettings = viewModel::onOpenSettings,
        onOpenBatteryGuide = onOpenBatteryGuide,
        modifier = modifier,
        batteryOptimizationOff = rememberBatteryOptimizationOff(),
    )
}

/** 설정 > 권한·기록 안정성(디자인 186). 머리 소품 아래 권한 카드와 "배터리" 구역을 둔다. 머리 소품 배지는 권한 상태를 따른다. */
@Composable
fun PermissionSettingsScreen(
    permission: PermissionState?,
    onBack: (() -> Unit)?,
    onOpenSettings: () -> Unit,
    onOpenBatteryGuide: () -> Unit,
    modifier: Modifier = Modifier,
    batteryOptimizationOff: Boolean? = null,
) {
    LearnRunSettingsPage(
        title = stringResource(R.string.permission_settings_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.permission_settings_back),
        modifier = modifier,
        headerObject = permission?.headerObject() ?: SettingsObjectKind.Perm(),
    ) {
        PermissionSettingsSection(
            permission = permission,
            onOpenSettings = onOpenSettings,
            onOpenBatteryGuide = onOpenBatteryGuide,
            batteryOptimizationOff = batteryOptimizationOff,
        )
    }
}

/** 머리 소품 배지. 위치는 항상 허용 ✓, 사용 중에만 주황, 꺼짐 빨강이다. */
internal fun PermissionState.headerObject(): SettingsObjectKind.Perm =
    SettingsObjectKind.Perm(
        location =
            when (location) {
                LocationPermission.ALWAYS -> PermBadge.GRANTED
                LocationPermission.WHILE_IN_USE -> PermBadge.PARTIAL
                LocationPermission.NONE -> PermBadge.OFF
            },
        motion = if (cadenceAvailable) PermBadge.GRANTED else PermBadge.OFF,
        notification = if (notification == GrantState.GRANTED) PermBadge.GRANTED else PermBadge.OFF,
    )

/**
 * 권한 상태 카드와 "배터리"(배터리 안내 재진입, FR-011). 배터리 행을 누르면 배터리 안내를 연다.
 * 비적용 동작 권한(API 28)은 행을 숨기고, 알림은 OS 버전과 관계없이 켜짐 여부를 보여 준다. 꺼진 권한 아래에는 휴대폰 설정으로 가는 키를 둔다.
 * [batteryOptimizationOff]는 OS에서 읽은 배터리 최적화 제외 여부이고, 읽지 못하면 안내를 봤는지로 대신한다.
 */
@Composable
fun PermissionSettingsSection(
    permission: PermissionState?,
    onOpenSettings: () -> Unit,
    onOpenBatteryGuide: () -> Unit,
    modifier: Modifier = Modifier,
    batteryOptimizationOff: Boolean? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.section)) {
        if (permission != null) {
            PermissionCard(permission, onOpenSettings)
        }
        // 머리는 아래 카드에 조금 더 붙는다(원본 위 18·아래 10).
        Column(Modifier.padding(top = spacing.xxs), verticalArrangement = Arrangement.spacedBy(spacing.sm + spacing.xxs / 2)) {
            LearnRunSettingsGroupHeader(
                title = stringResource(R.string.permission_settings_battery),
                icon = DesignR.drawable.ic_lucide_battery,
                tone = SettingsKeyTone.GREEN,
            )
            LearnRunSettingsCard {
                val exempt = batteryOptimizationOff ?: (permission?.batteryGuideSeen == true)
                LearnRunSettingsRow(
                    title = stringResource(R.string.permission_settings_battery_exempt),
                    description = stringResource(R.string.permission_settings_battery_exempt_note),
                    onClick = onOpenBatteryGuide,
                    modifier = Modifier.testTag(PermissionSettingsTestTags.BATTERY_GUIDE),
                    trailing = {
                        Text(
                            text =
                                stringResource(
                                    if (exempt) R.string.permission_settings_battery_set else R.string.permission_settings_battery_check,
                                ),
                            style = LearnRunTheme.typography.label,
                            color = if (exempt) colors.successText else colors.cautionText,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionCard(
    permission: PermissionState,
    onOpenSettings: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val locationGranted = permission.location == LocationPermission.ALWAYS
    val activityGranted = !permission.activityApplicable || permission.activity == GrantState.GRANTED
    val notificationGranted = permission.notification == GrantState.GRANTED
    // 휴대폰 설정 키의 test tag는 처음 꺼진 줄에만 붙인다.
    val firstOff =
        when {
            !locationGranted -> PermissionSettingsTestTags.LOCATION
            !activityGranted -> PermissionSettingsTestTags.ACTIVITY
            !notificationGranted -> PermissionSettingsTestTags.NOTIFICATION
            else -> null
        }
    LearnRunSettingsCard {
        val (location, locationColor) =
            when (permission.location) {
                LocationPermission.ALWAYS -> R.string.permission_settings_granted to colors.successText
                LocationPermission.WHILE_IN_USE -> R.string.permission_settings_while_in_use to colors.warningText
                LocationPermission.NONE -> R.string.permission_settings_denied to colors.cautionText
            }
        StatusRow(
            title = R.string.permission_location_title,
            required = true,
            value = location,
            valueColor = locationColor,
            note =
                when (permission.location) {
                    LocationPermission.ALWAYS -> R.string.permission_settings_location_always_note
                    LocationPermission.WHILE_IN_USE -> R.string.permission_settings_location_while_in_use_note
                    LocationPermission.NONE -> R.string.permission_settings_location_none_note
                },
            icon = DesignR.drawable.ic_lucide_map_pin,
            tone = SettingsKeyTone.GREEN,
            tag = PermissionSettingsTestTags.LOCATION,
            fixTagged = firstOff == PermissionSettingsTestTags.LOCATION,
            onFix = onOpenSettings.takeUnless { locationGranted },
            divider = false,
        )
        if (permission.activityApplicable) {
            StatusRow(
                title = R.string.permission_activity_title,
                required = true,
                value = permission.activity.label(),
                valueColor = permission.activity.color(),
                note =
                    if (activityGranted) R.string.permission_settings_activity_note else R.string.permission_settings_activity_denied_note,
                icon = DesignR.drawable.ic_lucide_activity,
                tone = SettingsKeyTone.GREEN,
                tag = PermissionSettingsTestTags.ACTIVITY,
                fixTagged = firstOff == PermissionSettingsTestTags.ACTIVITY,
                onFix = onOpenSettings.takeUnless { activityGranted },
            )
        }
        StatusRow(
            title = R.string.permission_notification_title,
            required = false,
            value = permission.notification.label(),
            valueColor = permission.notification.color(),
            note =
                if (notificationGranted) {
                    R.string.permission_settings_notification_note
                } else {
                    R.string.permission_settings_notification_denied_note
                },
            icon = DesignR.drawable.ic_lucide_bell,
            tone = SettingsKeyTone.ORANGE,
            tag = PermissionSettingsTestTags.NOTIFICATION,
            fixTagged = firstOff == PermissionSettingsTestTags.NOTIFICATION,
            onFix = onOpenSettings.takeUnless { notificationGranted },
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
private fun GrantState.color(): Color =
    when (this) {
        GrantState.GRANTED -> LearnRunTheme.colors.successText
        GrantState.DENIED -> LearnRunTheme.colors.cautionText
    }

/** 권한 한 줄. 색 아이콘 키, 이름과 필수·선택 표시, 설명, 오른쪽 상태. [onFix]가 있으면 설명 아래 휴대폰 설정 키를 둔다. */
@Composable
private fun StatusRow(
    @StringRes title: Int,
    required: Boolean,
    @StringRes value: Int,
    valueColor: Color,
    @StringRes note: Int,
    @DrawableRes icon: Int,
    tone: SettingsKeyTone,
    tag: String,
    fixTagged: Boolean,
    onFix: (() -> Unit)?,
    divider: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(Modifier.fillMaxWidth().testTag(tag)) {
        if (divider) HorizontalDivider(color = colors.line)
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = spacing.xxs, end = spacing.xxs, top = spacing.md, bottom = spacing.section),
            horizontalArrangement = Arrangement.spacedBy(spacing.md),
        ) {
            SettingsKey(icon = icon, tone = tone)
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    Text(text = stringResource(title), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                    LearnRunPill(
                        text =
                            stringResource(
                                if (required) R.string.permission_settings_required else R.string.permission_settings_optional,
                            ),
                        small = true,
                    )
                }
                Text(
                    text = stringResource(note),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
                if (onFix != null) {
                    LearnRunCautionButton(
                        text = stringResource(R.string.permission_settings_open_os),
                        onClick = onFix,
                        compact = true,
                        modifier =
                            Modifier
                                .padding(top = spacing.sm)
                                .then(if (fixTagged) Modifier.testTag(PermissionSettingsTestTags.OPEN_OS_SETTINGS) else Modifier),
                    )
                }
            }
            Text(text = stringResource(value), style = LearnRunTheme.typography.label, color = valueColor)
        }
    }
}
