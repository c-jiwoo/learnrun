package com.learnrun.app.settings

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import com.learnrun.app.BuildConfig
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunAvatar
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunPageHeading
import com.learnrun.core.designsystem.component.LearnRunSettingsCard
import com.learnrun.core.designsystem.component.LearnRunSettingsGroupHeader
import com.learnrun.core.designsystem.component.LearnRunSettingsRow
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTopBarDefaults
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.ScrollToTopOnTabReselect
import com.learnrun.core.designsystem.component.StaggeredColumn
import com.learnrun.core.designsystem.component.diorama.SettingsKeyTone
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.component.settingsBackdrop
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.watch.WatchStatus
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

// FR-027 그룹 순서. 화면에는 선언 순서대로 보여 준다.
enum class SettingsGroup(
    @param:StringRes val title: Int,
) {
    ACCOUNT(R.string.settings_group_account),
    GOAL_RUNNING(R.string.settings_group_goal_running),
    NOTIFICATION(R.string.settings_group_notification),
    CONNECTION(R.string.settings_group_connection),
    PERMISSION_RELIABILITY(R.string.settings_group_permission_reliability),
    PRIVACY_CONSENT(R.string.settings_group_privacy_consent),
}

/**
 * 설정 항목. [toggle]이면 메인 화면 안 스위치로 바로 바꾸고 따로 화면이 없다.
 * 나머지는 app 모듈 route(`settings/{routeSegment}`)로 간다. 계정은 프로필 카드 하나로 들어가 그 안에서 닉네임·로그아웃·삭제를 한다.
 * 러닝 알림은 행 하나로 켜짐·시간·요일을 보여 주고 알림 화면에서 바꾼다. 워치와 Health Connect는 한 화면이라 행도 하나다.
 * 친구 설정은 친구 탭에서 열고, 자동 일시정지는 없앴다(2026-11-06).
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
    VOICE_GUIDE(SettingsGroup.GOAL_RUNNING, R.string.settings_item_voice_guide, "voice-guide", toggle = true), // 006
    GOAL_AUTO_FINISH(SettingsGroup.GOAL_RUNNING, R.string.settings_item_goal_auto_finish, "goal-auto-finish", toggle = true), // 006 FR-025
    NOTIFICATION(SettingsGroup.NOTIFICATION, R.string.settings_item_run_reminder, "notification"), // 012
    WEEKLY_REPORT(SettingsGroup.NOTIFICATION, R.string.settings_item_weekly_report, "weekly-report", toggle = true), // 018
    WATCH(SettingsGroup.CONNECTION, R.string.settings_item_watch, "watch"), // 013
    PERMISSION(SettingsGroup.PERMISSION_RELIABILITY, R.string.settings_item_permission, "permission"), // FR-009·FR-012
    BATTERY(SettingsGroup.PERMISSION_RELIABILITY, R.string.settings_item_battery, "battery"), // FR-011
    CONSENT(SettingsGroup.PRIVACY_CONSENT, R.string.settings_item_consent, "consent"), // FR-016
    PRIVACY_POLICY(SettingsGroup.PRIVACY_CONSENT, R.string.settings_item_privacy_policy, "privacy-policy"), // FR-016
}

/** 화면에 보이는 그룹·항목. 친구 설정이 친구 탭으로 가서 기능 플래그와 무관하다. */
fun visibleSettingsGroups(): List<SettingsGroup> = SettingsGroup.entries

fun visibleSettingsItems(): List<SettingsItem> = SettingsItem.entries

object SettingsTestTags {
    const val GROUP_HEADER = "settings_group_header"
    const val VERSION = "settings_version"

    fun item(item: SettingsItem) = "settings_item_${item.name}"
}

/**
 * 설정 메인(FR-027, 디자인 176). 계정은 프로필 카드, 나머지 그룹은 현재 값과 설명이 붙은 행이다.
 * [summary]에서 null인 값(아직 읽지 못했거나 저장소가 없는 값)은 보여 주지 않는다. [voiceGuideOn]이 null이면 음성 안내 스위치도 화면 안 상태로만 바뀐다.
 * [goalAutoFinishOn]도 같다(006 FR-025 "목표 달성 시 자동 종료", 2026-11-17).
 */
@Composable
fun SettingsScreen(
    onItemClick: (SettingsItem) -> Unit,
    modifier: Modifier = Modifier,
    summary: SettingsSummary = SettingsSummary(),
    voiceGuideOn: Boolean? = null,
    onVoiceGuideChange: (Boolean) -> Unit = {},
    goalAutoFinishOn: Boolean? = null,
    onGoalAutoFinishChange: (Boolean) -> Unit = {},
    appVersion: String = BuildConfig.VERSION_NAME,
    // 018 "주간 리포트 알림"을 프로필에 저장한다. 없으면 화면 안 상태로만 바뀐다.
    onWeeklyReportChange: ((Boolean) -> Unit)? = null,
) {
    val values = summary
    val spacing = LearnRunTheme.spacing
    var localVoice by rememberSaveable { mutableStateOf(true) }
    var localGoalAutoFinish by rememberSaveable { mutableStateOf(true) }
    var localWeeklyReport by rememberSaveable { mutableStateOf(true) }
    val toggles =
        mapOf(
            SettingsItem.VOICE_GUIDE to
                ((voiceGuideOn ?: localVoice) to { on: Boolean -> if (voiceGuideOn == null) localVoice = on else onVoiceGuideChange(on) }),
            SettingsItem.GOAL_AUTO_FINISH to
                (
                    (goalAutoFinishOn ?: localGoalAutoFinish) to { on: Boolean ->
                        if (goalAutoFinishOn == null) localGoalAutoFinish = on else onGoalAutoFinishChange(on)
                    }
                ),
            SettingsItem.WEEKLY_REPORT to
                (
                    (values.weeklyReportOn ?: localWeeklyReport) to { on: Boolean ->
                        if (onWeeklyReportChange != null) onWeeklyReportChange(on) else localWeeklyReport = on
                    }
                ),
        )
    val items = visibleSettingsItems().groupBy { it.group }
    // 항목 수가 적어 LazyColumn 대신 모두 그린다. 설정 탭을 다시 누르면 맨 위로 올린다.
    val scroll = rememberScrollState()
    ScrollToTopOnTabReselect(scroll)
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .settingsBackdrop()
                .verticalScroll(scroll)
                .padding(horizontal = spacing.screenHorizontal)
                // 제목은 기록 탭 제목·하위 화면 뒤로 키 줄과 같은 높이(상태 표시줄 + pageTopPadding)에 둔다(S15P31E104-676).
                .windowInsetsPadding(LearnRunTopBarDefaults.pageTopInsets)
                .padding(bottom = spacing.xxl + LocalNavIslandInset.current),
    ) {
        // 제목이 먼저 올라오고 그룹이 한 순서씩 늦게 뒤따른다. 탭을 바꿀 때 제목만 먼저 바뀌어 보이지 않게 한다(S15P31E104-671).
        LearnRunPageHeading(
            eyebrow = null,
            title = stringResource(R.string.settings_title),
            modifier = Modifier.enterUp(),
        )
        StaggeredColumn(
            modifier = Modifier.fillMaxWidth().padding(top = spacing.xl + spacing.sm),
            delayMillis = LearnRunTheme.motion.staggerMillis,
            // 원본 그룹 사이 간격은 22다.
            verticalArrangement = Arrangement.spacedBy(spacing.xl + spacing.xxs / 2),
        ) {
            visibleSettingsGroups().forEach { group ->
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
                                if (toggle != null) {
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

/** 원본 계정 카드. 아바타 키캡과 닉네임·지형·단계·XP를 보인다. 누르면 프로필(닉네임·개인 정보·로그아웃)로 간다. 값이 없는 칸은 비운다. */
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
                .testTag(SettingsTestTags.item(SettingsItem.PROFILE)),
        // 눌림 물결이 카드 모양 밖으로 네모나게 번지지 않도록 카드의 onClick을 쓴다(S15P31E104-670).
        onClick = onClick,
        contentPadding = PaddingValues(start = spacing.sm, end = spacing.lg, top = spacing.sm, bottom = spacing.sm),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            val avatar = values.avatar
            val image = remember(avatar) { avatar?.let { BitmapFactory.decodeByteArray(it.bytes, 0, it.bytes.size)?.asImageBitmap() } }
            LearnRunAvatar(
                initial = nickname.take(1),
                image = image,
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
        description = item.description(values),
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
    LearnRunSettingsRow(
        title = stringResource(item.title),
        description = item.description(values),
        divider = divider,
        // 개인정보 처리방침도 앱 안 화면(019 FR-012)이라 다른 행처럼 꺾쇠를 둔다.
        onClick = onClick,
        modifier = Modifier.testTag(SettingsTestTags.item(item)),
        trailing = {
            val value = item.value(values)
            if (value != null) {
                Text(text = value.first, style = LearnRunTheme.typography.bodySmall, color = value.second)
            }
        },
    )
}

/** 행 제목 아래 설명. 오른쪽 값과 같은 말을 하는 설명은 두지 않는다. 없으면 null. */
@Composable
private fun SettingsItem.description(values: SettingsSummary): String? =
    when (this) {
        SettingsItem.VOICE_GUIDE -> {
            stringResource(R.string.settings_desc_voice_guide)
        }

        SettingsItem.GOAL_AUTO_FINISH -> {
            stringResource(R.string.settings_desc_goal_auto_finish)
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

        SettingsItem.CONSENT -> {
            stringResource(R.string.settings_desc_consent)
        }

        else -> {
            null
        }
    }

/**
 * 운동 목표 행 값. 온보딩 카드 이름(시간 고정·거리 고정)과 고정값, 최종 목표가 있으면 최종 목표를 " · "로 잇는다(002 FR-028·029).
 * 예: "시간 고정 · 30분 · 5.9km", "거리 고정 · 5km · 28분". 예전에 초까지 넣은 목표 기록은 "28분 30초"로 그대로 보인다.
 */
@Composable
private fun goalValue(values: SettingsSummary): String? {
    @Composable
    fun km(meters: Double) =
        stringResource(
            R.string.settings_value_goal_km,
            BigDecimal
                .valueOf(meters)
                .movePointLeft(3)
                .stripTrailingZeros()
                .toPlainString(),
        )

    @Composable
    fun record(ms: Long): String {
        val totalSeconds = ms / MS_PER_SECOND
        val minutes = (totalSeconds / SECONDS_PER_MINUTE).toInt()
        val seconds = (totalSeconds % SECONDS_PER_MINUTE).toInt()
        return if (seconds == 0) {
            stringResource(R.string.settings_value_goal_minutes, minutes)
        } else {
            stringResource(R.string.settings_value_goal_minutes_seconds, minutes, seconds)
        }
    }
    val parts =
        when (val goal = values.goal ?: return null) {
            is GoalSummary.FixedDuration -> {
                listOfNotNull(
                    stringResource(R.string.settings_value_goal_fixed_duration),
                    stringResource(R.string.settings_value_goal_minutes, goal.fixedMinutes),
                    goal.finalDistanceMeters?.let { km(it) },
                )
            }

            is GoalSummary.FixedDistance -> {
                listOfNotNull(
                    stringResource(R.string.settings_value_goal_fixed_distance),
                    km(goal.fixedDistanceMeters),
                    goal.finalTimeMs?.let { record(it) },
                )
            }
        }
    return parts.joinToString(stringResource(R.string.settings_value_goal_separator))
}

private const val MS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L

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
            if (!reminder.enabled) return plain(stringResource(R.string.settings_value_off))
            val time = reminder.time?.let { timeText(it) }
            val days =
                when (reminder.days.size) {
                    0 -> stringResource(R.string.settings_value_no_days)
                    DayOfWeek.entries.size -> stringResource(R.string.settings_value_every_day)
                    else -> dayNames(reminder.days, stringResource(R.string.settings_value_days_separator))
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

        // 워치 화면 상태 태그와 같은 이름을 쓴다.
        SettingsItem.WATCH -> {
            values.watchStatus?.let {
                plain(
                    stringResource(
                        when (it) {
                            WatchStatus.CONNECTED -> R.string.settings_value_connected
                            WatchStatus.NO_PERMISSION -> R.string.settings_value_watch_no_permission
                            WatchStatus.DISCONNECTED -> R.string.settings_value_watch_disconnected
                            WatchStatus.NOT_PAIRED -> R.string.settings_value_not_connected
                        },
                    ),
                )
            }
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

/** 고른 요일을 월요일부터 "월·수·금"처럼 잇는다. */
internal fun dayNames(
    days: Set<DayOfWeek>,
    separator: String,
): String = days.sorted().joinToString(separator) { it.getDisplayName(TextStyle.SHORT, Locale.KOREAN) }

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
    }

private fun SettingsGroup.tone(): SettingsKeyTone =
    when (this) {
        SettingsGroup.ACCOUNT -> SettingsKeyTone.SLATE
        SettingsGroup.GOAL_RUNNING -> SettingsKeyTone.PRIMARY
        SettingsGroup.NOTIFICATION -> SettingsKeyTone.ORANGE
        SettingsGroup.CONNECTION -> SettingsKeyTone.CYAN
        SettingsGroup.PERMISSION_RELIABILITY -> SettingsKeyTone.GREEN
        SettingsGroup.PRIVACY_CONSENT -> SettingsKeyTone.PURPLE
    }
