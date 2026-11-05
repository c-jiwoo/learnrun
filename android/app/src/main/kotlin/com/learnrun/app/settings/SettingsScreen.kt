package com.learnrun.app.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import com.learnrun.app.AppFeatureFlags
import com.learnrun.app.BuildConfig
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunAvatar
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunPageHeading
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsGroupHeader
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.StaggeredColumn
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.settingsBackdrop
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalTime
import java.util.Locale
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

/**
 * 설정 항목. [toggle]이면 메인 화면 안 스위치로 바로 바꾸고 따로 화면이 없다.
 * 나머지는 app 모듈 route(`settings/{routeSegment}`)로 간다. 계정은 프로필 카드 하나로 들어가 그 안에서 닉네임·로그아웃·삭제를 한다.
 */
enum class SettingsItem(
    val group: SettingsGroup,
    @param:StringRes val title: Int,
    val routeSegment: String,
    val toggle: Boolean = false,
) {
    PROFILE(SettingsGroup.ACCOUNT, R.string.settings_item_profile, "profile"), // FR-002·FR-004
    GOAL(SettingsGroup.GOAL_RUNNING, R.string.settings_item_goal, "goal"), // 002
    WEEKLY_FREQUENCY(SettingsGroup.GOAL_RUNNING, R.string.settings_item_weekly_frequency, "weekly-frequency"), // 002
    AUTO_PAUSE(SettingsGroup.GOAL_RUNNING, R.string.settings_item_auto_pause, "auto-pause", toggle = true), // 005
    VOICE_GUIDE(SettingsGroup.GOAL_RUNNING, R.string.settings_item_voice_guide, "voice-guide", toggle = true), // 006
    RUN_REMINDER(SettingsGroup.NOTIFICATION, R.string.settings_item_run_reminder, "run-reminder", toggle = true), // 012
    NOTIFICATION(SettingsGroup.NOTIFICATION, R.string.settings_item_notification, "notification"), // 012
    WEEKLY_REPORT(SettingsGroup.NOTIFICATION, R.string.settings_item_weekly_report, "weekly-report", toggle = true), // 018
    WATCH(SettingsGroup.CONNECTION, R.string.settings_item_watch, "watch"), // 013
    HEALTH_CONNECT(SettingsGroup.CONNECTION, R.string.settings_item_health_connect, "health-connect"), // 013
    PERMISSION(SettingsGroup.PERMISSION_RELIABILITY, R.string.settings_item_permission, "permission"), // FR-009·FR-012
    BATTERY(SettingsGroup.PERMISSION_RELIABILITY, R.string.settings_item_battery, "battery"), // FR-011
    CONSENT(SettingsGroup.PRIVACY_CONSENT, R.string.settings_item_consent, "consent"), // FR-016
    PRIVACY_POLICY(SettingsGroup.PRIVACY_CONSENT, R.string.settings_item_privacy_policy, "privacy-policy"), // FR-016
    FRIENDS(SettingsGroup.FRIENDS, R.string.settings_item_friends, "friends"), // 014
}

fun visibleSettingsGroups(flags: AppFeatureFlags): List<SettingsGroup> = SettingsGroup.entries.filter { !it.mvp2 || flags.friendsEnabled }

fun visibleSettingsItems(flags: AppFeatureFlags): List<SettingsItem> {
    val groups = visibleSettingsGroups(flags).toSet()
    return SettingsItem.entries.filter { it.group in groups }
}

object SettingsTestTags {
    const val GROUP_HEADER = "settings_group_header"
    const val VERSION = "settings_version"

    fun item(item: SettingsItem) = "settings_item_${item.name}"
}

/**
 * 설정 메인(FR-027, 디자인 176). 계정은 프로필 카드, 나머지 그룹은 현재 값과 설명이 붙은 행이다.
 * [summary]에서 null인 값(아직 읽지 못했거나 저장소가 없는 값)은 보여 주지 않는다. [voiceGuideOn]이 null이면 음성 안내 스위치도 화면 안 상태로만 바뀐다.
 * 자동 일시정지·달리기 알림 스위치는 담당 spec이 저장소를 만들기 전까지 화면 안 상태다.
 */
@Composable
fun SettingsScreen(
    featureFlags: AppFeatureFlags,
    onItemClick: (SettingsItem) -> Unit,
    modifier: Modifier = Modifier,
    summary: SettingsSummary = SettingsSummary(),
    voiceGuideOn: Boolean? = null,
    onVoiceGuideChange: (Boolean) -> Unit = {},
    appVersion: String = BuildConfig.VERSION_NAME,
    // "목표·달리기"의 자동 일시정지는 다른 화면으로 가지 않고 이 자리에서 바로 켜고 끈다(005 FR-029). 없으면 일반 항목이다.
    autoPauseItem: (@Composable (divider: Boolean) -> Unit)? = null,
    // 018 "주간 리포트 알림"을 프로필에 저장한다. 없으면 화면 안 상태로만 바뀐다.
    onWeeklyReportChange: ((Boolean) -> Unit)? = null,
) {
    val values = summary
    val spacing = LearnRunTheme.spacing
    var autoPause by rememberSaveable { mutableStateOf(true) }
    var localVoice by rememberSaveable { mutableStateOf(true) }
    var reminder by rememberSaveable(values.reminder?.enabled) { mutableStateOf(values.reminder?.enabled ?: false) }
    var localWeeklyReport by rememberSaveable { mutableStateOf(true) }
    val toggles =
        mapOf(
            SettingsItem.AUTO_PAUSE to (autoPause to { on: Boolean -> autoPause = on }),
            SettingsItem.VOICE_GUIDE to
                ((voiceGuideOn ?: localVoice) to { on: Boolean -> if (voiceGuideOn == null) localVoice = on else onVoiceGuideChange(on) }),
            // 요일을 고르기 전에는 켤 수 없어 알림 화면으로 보낸다.
            SettingsItem.RUN_REMINDER to
                (
                    reminder to { on: Boolean ->
                        if (on && values.reminder?.days.isNullOrEmpty()) onItemClick(SettingsItem.NOTIFICATION) else reminder = on
                    }
                ),
            SettingsItem.WEEKLY_REPORT to
                (
                    (values.weeklyReportOn ?: localWeeklyReport) to { on: Boolean ->
                        if (onWeeklyReportChange != null) onWeeklyReportChange(on) else localWeeklyReport = on
                    }
                ),
        )
    val items = visibleSettingsItems(featureFlags).groupBy { it.group }
    // 항목 수가 적어 LazyColumn 대신 모두 그린다.
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .settingsBackdrop()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal)
                .padding(top = spacing.xxl + spacing.xl + spacing.sm, bottom = spacing.xxl + LocalNavIslandInset.current),
    ) {
        LearnRunPageHeading(eyebrow = stringResource(R.string.settings_eyebrow), title = stringResource(R.string.settings_title))
        StaggeredColumn(
            modifier = Modifier.fillMaxWidth().padding(top = spacing.xl + spacing.sm),
            // 원본 그룹 사이 간격은 22다.
            verticalArrangement = Arrangement.spacedBy(spacing.xl + spacing.xxs / 2),
        ) {
            visibleSettingsGroups(featureFlags).forEach { group ->
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    LearnRunSettingsGroupHeader(
                        title = stringResource(group.title),
                        icon = group.icon(),
                        tone = group.tone(),
                        textModifier = Modifier.testTag(SettingsTestTags.GROUP_HEADER),
                    )
                    if (group == SettingsGroup.ACCOUNT) {
                        ProfileCard(values, onClick = { onItemClick(SettingsItem.PROFILE) })
                    } else {
                        LearnRunSettingsCard {
                            items[group].orEmpty().forEachIndexed { index, item ->
                                val toggle = toggles[item]
                                if (item == SettingsItem.AUTO_PAUSE && autoPauseItem != null) {
                                    Box(Modifier.testTag(SettingsTestTags.item(item))) { autoPauseItem(index > 0) }
                                } else if (toggle != null) {
                                    ToggleRow(item, values, checked = toggle.first, onCheckedChange = toggle.second, divider = index > 0)
                                } else {
                                    LinkRow(item, values, divider = index > 0, onClick = { onItemClick(item) })
                                }
                            }
                        }
                    }
                }
            }
            Text(
                text = stringResource(R.string.settings_version, appVersion),
                style = LearnRunTheme.typography.caption,
                color = LearnRunTheme.colors.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag(SettingsTestTags.VERSION),
            )
        }
    }
}

/** 원본 계정 카드. 아바타 키캡과 닉네임·지형·단계·XP, 그 아래 프로필에서 바꿀 수 있는 것을 적는다. 값이 없는 칸은 비운다. */
@Composable
private fun ProfileCard(
    values: SettingsSummary,
    onClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val place = values.stage?.let { stringResource(R.string.settings_profile_place, LearnRunTheme.zones.forStage(it).name, it) }
    val xp = values.totalXp?.let { stringResource(R.string.settings_profile_xp, NumberFormat.getIntegerInstance(Locale.KOREA).format(it)) }
    val caption = listOfNotNull(place, xp).joinToString(stringResource(R.string.settings_value_separator))
    val nickname = values.nickname.orEmpty()
    LearnRunCard(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onClick)
                .testTag(SettingsTestTags.item(SettingsItem.PROFILE)),
        contentPadding = PaddingValues(start = spacing.sm, end = spacing.lg, top = spacing.sm, bottom = spacing.sm),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            LearnRunAvatar(
                initial = nickname.take(1),
                modifier = Modifier.padding(start = spacing.sm, top = spacing.xxs, bottom = spacing.sm),
            )
            Column(Modifier.weight(1f)) {
                Text(text = nickname, style = LearnRunTheme.typography.headline, color = colors.textPrimary)
                if (caption.isNotEmpty()) {
                    Text(
                        text = caption,
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(top = spacing.xxs),
                    )
                }
                Text(
                    text = stringResource(R.string.settings_profile_hint),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.primaryText,
                    modifier = Modifier.padding(top = spacing.sm),
                )
            }
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_chevron_right),
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
        }
    }
}

@Composable
private fun ToggleRow(
    item: SettingsItem,
    values: SettingsSummary,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    divider: Boolean,
) {
    val title = stringResource(item.title)
    LearnRunSettingsRow(
        title = title,
        description = item.description(values, checked),
        divider = divider,
        modifier = Modifier.testTag(SettingsTestTags.item(item)),
        trailing = {
            LearnRunSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { contentDescription = title },
            )
        },
    )
}

@Composable
private fun LinkRow(
    item: SettingsItem,
    values: SettingsSummary,
    divider: Boolean,
    onClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val external = item == SettingsItem.PRIVACY_POLICY
    LearnRunSettingsRow(
        title = stringResource(item.title),
        description = item.description(values, checked = false),
        divider = divider,
        // 바깥 문서로 가는 행은 꺾쇠 대신 바깥 링크 표시를 둔다.
        onClick = onClick.takeUnless { external },
        modifier =
            Modifier
                .then(if (external) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .testTag(SettingsTestTags.item(item)),
        trailing = {
            val value = item.value(values)
            if (value != null) {
                Text(text = value.first, style = LearnRunTheme.typography.bodySmall, color = value.second)
            }
            if (external) {
                Icon(
                    painter = painterResource(DesignR.drawable.ic_lucide_external_link),
                    contentDescription = null,
                    tint = colors.textSecondary,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                )
            }
        },
    )
}

/** 행 제목 아래 설명. 없으면 null. */
@Composable
private fun SettingsItem.description(
    values: SettingsSummary,
    checked: Boolean,
): String? =
    when (this) {
        SettingsItem.GOAL -> {
            stringResource(R.string.settings_desc_goal)
        }

        SettingsItem.AUTO_PAUSE -> {
            stringResource(R.string.settings_desc_auto_pause)
        }

        SettingsItem.VOICE_GUIDE -> {
            stringResource(R.string.settings_desc_voice_guide)
        }

        SettingsItem.RUN_REMINDER -> {
            values.reminder?.time?.let { time ->
                if (checked) {
                    stringResource(R.string.settings_desc_run_reminder_on, timeText(time))
                } else {
                    stringResource(R.string.settings_desc_run_reminder_off, timeText(time))
                }
            }
        }

        SettingsItem.WEEKLY_REPORT -> {
            if (values.weeklyReportBlocked == true) {
                stringResource(R.string.settings_desc_weekly_report_blocked)
            } else {
                stringResource(R.string.settings_desc_weekly_report)
            }
        }

        SettingsItem.WATCH -> {
            stringResource(R.string.settings_desc_watch)
        }

        SettingsItem.HEALTH_CONNECT -> {
            stringResource(R.string.settings_desc_health_connect)
        }

        SettingsItem.BATTERY -> {
            stringResource(R.string.settings_desc_battery)
        }

        SettingsItem.CONSENT -> {
            stringResource(R.string.settings_desc_consent)
        }

        else -> {
            null
        }
    }

/** 운동 목표 행 값. 시간·거리 목표가 비어 있으면 편집 화면과 같게 "목표 없음"을 쓴다. */
@Composable
private fun goalValue(values: SettingsSummary): String? {
    fun km(meters: Double) =
        BigDecimal
            .valueOf(meters)
            .movePointLeft(3)
            .stripTrailingZeros()
            .toPlainString()
    return when {
        values.weightLoss || values.goalAxis == Axis.WEIGHT -> {
            values.targetWeightKg?.let {
                stringResource(R.string.settings_value_goal_weight_target, BigDecimal.valueOf(it).stripTrailingZeros().toPlainString())
            } ?: stringResource(R.string.settings_value_goal_weight)
        }

        values.goalAxis == Axis.DISTANCE -> {
            values.goalDistanceMeters?.let { stringResource(R.string.settings_value_goal_distance, km(it)) }
                ?: stringResource(R.string.settings_value_goal_distance_none)
        }

        values.goalAxis == Axis.RECORD -> {
            values.goalDistanceMeters?.let { stringResource(R.string.settings_value_goal_record, km(it)) }
                ?: stringResource(R.string.settings_value_goal_record_none)
        }

        values.goalAxis == Axis.DURATION -> {
            values.goalMinutes?.let { stringResource(R.string.settings_value_goal, it) }
                ?: stringResource(R.string.settings_value_goal_duration_none)
        }

        // 목표 종류를 아직 읽지 못했으면 시간 목표만 보인다.
        else -> {
            values.goalMinutes?.let { stringResource(R.string.settings_value_goal, it) }
        }
    }
}

/** 행 오른쪽 현재 값과 색. 없으면 null. */
@Composable
private fun SettingsItem.value(values: SettingsSummary): Pair<AnnotatedString, Color>? {
    val colors = LearnRunTheme.colors

    fun plain(
        text: String,
        color: Color = colors.textSecondary,
    ) = AnnotatedString(text) to color
    return when (this) {
        SettingsItem.GOAL -> {
            goalValue(values)?.let { plain(it) }
        }

        SettingsItem.WEEKLY_FREQUENCY -> {
            values.weeklyFrequency?.let { plain(stringResource(R.string.settings_value_weekly_frequency, it)) }
        }

        SettingsItem.NOTIFICATION -> {
            val reminder = values.reminder ?: return null
            val time = reminder.time?.let { timeText(it) }
            val days =
                if (reminder.days.isEmpty()) {
                    stringResource(R.string.settings_value_no_days)
                } else {
                    stringResource(R.string.settings_value_days, reminder.days.size)
                }
            val separator = stringResource(R.string.settings_value_separator)
            buildAnnotatedString {
                if (time != null) {
                    withStyle(
                        LearnRunTheme.typography.numberSmall
                            .toSpanStyle()
                            .copy(color = colors.textPrimary),
                    ) { append(time) }
                    append(separator)
                }
                append(days)
            } to colors.textSecondary
        }

        SettingsItem.WATCH -> {
            values.watchConnected?.let {
                plain(stringResource(if (it) R.string.settings_value_connected else R.string.settings_value_not_connected))
            }
        }

        SettingsItem.HEALTH_CONNECT -> {
            values.healthConnectOn?.let { plain(stringResource(if (it) R.string.settings_value_on else R.string.settings_value_off)) }
        }

        SettingsItem.PERMISSION -> {
            val granted = values.allPermissionsGranted ?: return null
            if (granted) {
                bold(stringResource(R.string.settings_value_all_granted), colors.successText)
            } else {
                bold(stringResource(R.string.settings_value_needs_check), colors.cautionText)
            }
        }

        SettingsItem.BATTERY -> {
            val exempt = values.batteryExempt ?: return null
            if (exempt) {
                bold(stringResource(R.string.settings_value_battery_set), colors.successText)
            } else {
                bold(stringResource(R.string.settings_value_needs_check), colors.cautionText)
            }
        }

        SettingsItem.CONSENT -> {
            values.grantedConsents?.let { plain(stringResource(R.string.settings_value_consents, it)) }
        }

        else -> {
            null
        }
    }
}

@Composable
private fun bold(
    text: String,
    color: Color,
) = buildAnnotatedString {
    withStyle(SpanStyle(fontWeight = LearnRunTheme.typography.label.fontWeight)) { append(text) }
} to color

/** "오전 7:00"처럼 오전·오후와 12시간 시각. */
@Composable
internal fun timeText(time: LocalTime): String {
    val hour = (time.hour % HALF_DAY).let { if (it == 0) HALF_DAY else it }
    val meridiem = stringResource(if (time.hour < HALF_DAY) R.string.settings_time_am else R.string.settings_time_pm)
    return stringResource(R.string.settings_time, meridiem, hour, time.minute)
}

private const val HALF_DAY = 12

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
