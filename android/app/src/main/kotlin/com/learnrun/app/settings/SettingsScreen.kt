package com.learnrun.app.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsGroupHeader
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.R as DesignR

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
) {
    val spacing = LearnRunTheme.spacing
    val items = visibleSettingsItems(featureFlags).groupBy { it.group }
    // 항목 수가 적어 LazyColumn 대신 모두 그린다.
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xl, bottom = spacing.xxl),
        verticalArrangement = Arrangement.spacedBy(spacing.xl),
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = LearnRunTheme.typography.display,
            color = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = spacing.sm).semantics { heading() },
        )
        visibleSettingsGroups(featureFlags).forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                LearnRunSettingsGroupHeader(
                    title = stringResource(group.title),
                    icon = group.icon(),
                    tone = group.tone(),
                    textModifier = Modifier.testTag(SettingsTestTags.GROUP_HEADER),
                )
                LearnRunSettingsCard {
                    items[group].orEmpty().forEachIndexed { index, item ->
                        LearnRunSettingsRow(
                            title = stringResource(item.title),
                            divider = index > 0,
                            onClick = { onItemClick(item) },
                            modifier = Modifier.testTag(SettingsTestTags.item(item)),
                        )
                    }
                }
            }
        }
    }
}

// 그룹 머리 색 키. 원본 AllDStMain.dc.html의 그룹별 아이콘과 색을 따른다.
@DrawableRes
private fun SettingsGroup.icon(): Int =
    when (this) {
        SettingsGroup.ACCOUNT -> DesignR.drawable.ic_lucide_user
        SettingsGroup.GOAL_RUNNING -> DesignR.drawable.ic_lucide_target
        SettingsGroup.NOTIFICATION -> DesignR.drawable.ic_lucide_bell
        SettingsGroup.CONNECTION -> DesignR.drawable.ic_lucide_watch
        SettingsGroup.PERMISSION_RELIABILITY -> DesignR.drawable.ic_lucide_smartphone
        SettingsGroup.PRIVACY_CONSENT -> DesignR.drawable.ic_lucide_shield_check
        SettingsGroup.FRIENDS -> DesignR.drawable.ic_lucide_users
    }

private fun SettingsGroup.tone(): SettingsKeyTone =
    when (this) {
        SettingsGroup.ACCOUNT -> SettingsKeyTone.SLATE
        SettingsGroup.GOAL_RUNNING -> SettingsKeyTone.PRIMARY
        SettingsGroup.NOTIFICATION -> SettingsKeyTone.ORANGE
        SettingsGroup.CONNECTION -> SettingsKeyTone.CYAN
        SettingsGroup.PERMISSION_RELIABILITY -> SettingsKeyTone.GREEN
        SettingsGroup.PRIVACY_CONSENT -> SettingsKeyTone.PURPLE
        SettingsGroup.FRIENDS -> SettingsKeyTone.CYAN
    }
