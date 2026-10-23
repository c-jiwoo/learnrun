package com.learnrun.app.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

// FR-027 그룹 순서. 화면에는 선언 순서대로 보여 준다.
enum class SettingsGroup(
    @param:StringRes val title: Int,
    val mvp2: Boolean = false,
) {
    ACCOUNT(R.string.settings_group_account),
    GOAL_RUNNING(R.string.settings_group_goal_running),
    NOTIFICATION(R.string.settings_group_notification),
    CONNECTION(R.string.settings_group_connection),
    PERMISSION_RELIABILITY(R.string.settings_group_permission_reliability),
    PRIVACY_CONSENT(R.string.settings_group_privacy_consent),
    FRIENDS(R.string.settings_group_friends, mvp2 = true),
}

// 항목 동작은 담당 spec이 정한다. 여기서는 app 모듈 route 자리만 둔다.
enum class SettingsItem(
    val group: SettingsGroup,
    @param:StringRes val title: Int,
    val routeSegment: String,
) {
    NICKNAME(SettingsGroup.ACCOUNT, R.string.settings_item_nickname, "nickname"), // FR-002
    LOGOUT(SettingsGroup.ACCOUNT, R.string.settings_item_logout, "logout"), // FR-004
    DELETE_ACCOUNT(SettingsGroup.ACCOUNT, R.string.settings_item_delete_account, "delete-account"), // FR-004
    GOAL(SettingsGroup.GOAL_RUNNING, R.string.settings_item_goal, "goal"), // 002
    MEASUREMENT(SettingsGroup.GOAL_RUNNING, R.string.settings_item_measurement, "measurement"), // 003
    AUTO_PAUSE(SettingsGroup.GOAL_RUNNING, R.string.settings_item_auto_pause, "auto-pause"), // 005
    VOICE_GUIDE(SettingsGroup.GOAL_RUNNING, R.string.settings_item_voice_guide, "voice-guide"), // 006
    NOTIFICATION(SettingsGroup.NOTIFICATION, R.string.settings_item_notification, "notification"), // 012
    WATCH(SettingsGroup.CONNECTION, R.string.settings_item_watch, "watch"), // 013
    HEALTH_CONNECT(SettingsGroup.CONNECTION, R.string.settings_item_health_connect, "health-connect"), // 013
    PERMISSION(SettingsGroup.PERMISSION_RELIABILITY, R.string.settings_item_permission, "permission"), // FR-009·FR-012
    BATTERY(SettingsGroup.PERMISSION_RELIABILITY, R.string.settings_item_battery, "battery"), // FR-011
    CONSENT(SettingsGroup.PRIVACY_CONSENT, R.string.settings_item_consent, "consent"), // FR-016
    FRIENDS(SettingsGroup.FRIENDS, R.string.settings_item_friends, "friends"), // 014
}

fun visibleSettingsGroups(flags: AppFeatureFlags): List<SettingsGroup> = SettingsGroup.entries.filter { !it.mvp2 || flags.friendsEnabled }

fun visibleSettingsItems(flags: AppFeatureFlags): List<SettingsItem> {
    val groups = visibleSettingsGroups(flags).toSet()
    return SettingsItem.entries.filter { it.group in groups }
}

object SettingsTestTags {
    const val GROUP_HEADER = "settings_group_header"

    fun item(item: SettingsItem) = "settings_item_${item.name}"
}

@Composable
fun SettingsScreen(
    featureFlags: AppFeatureFlags,
    onItemClick: (SettingsItem) -> Unit,
    modifier: Modifier = Modifier,
    // "목표·달리기"의 자동 일시정지는 다른 화면으로 가지 않고 이 자리에서 바로 켜고 끈다(005 FR-029). 없으면 일반 항목이다.
    autoPauseItem: (@Composable () -> Unit)? = null,
) {
    val items = visibleSettingsItems(featureFlags).groupBy { it.group }
    // 항목 수가 적어 LazyColumn 대신 모두 그린다.
    Column(modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
        )
        visibleSettingsGroups(featureFlags).forEachIndexed { index, group ->
            if (index > 0) HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Text(
                text = stringResource(group.title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier =
                    Modifier
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .testTag(SettingsTestTags.GROUP_HEADER),
            )
            items[group].orEmpty().forEach { item ->
                if (item == SettingsItem.AUTO_PAUSE && autoPauseItem != null) {
                    Box(
                        Modifier
                            .padding(horizontal = LearnRunTheme.spacing.screenHorizontal, vertical = LearnRunTheme.spacing.sm)
                            .testTag(SettingsTestTags.item(item)),
                    ) { autoPauseItem() }
                    return@forEach
                }
                ListItem(
                    headlineContent = { Text(text = stringResource(item.title)) },
                    modifier =
                        Modifier
                            .testTag(SettingsTestTags.item(item))
                            .clickable { onItemClick(item) },
                )
            }
        }
    }
}
