package com.learnrun.feature.onboarding.reminder

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunChoiceChip
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.FirstRunReminderBell
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.designsystem.component.enterUp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.feature.onboarding.FirstRunDemo
import com.learnrun.feature.onboarding.OnboardingFrame
import com.learnrun.feature.onboarding.OnboardingHeading
import com.learnrun.feature.onboarding.OnboardingNextButton
import com.learnrun.feature.onboarding.OnboardingNotice
import com.learnrun.feature.onboarding.R
import com.learnrun.core.designsystem.R as DesignR

/**
 * 알림 단계 화면 틀. 012 알림 안내가 아래 버튼 칸 [actions], 내용 [content](제목), 가운데 칸 [centered](입력 카드)를 넘기면
 * 질문 1~3과 같은 틀(디오라마, 진행 막대 "질문 4 / 4", 뒤로 키)에 넣어 그린다. [centered]는 제목 아래 남는 공간 가운데에 둔다.
 * [modifier]는 틀(화면 전체)에 붙는다.
 */
typealias ReminderFrame = @Composable (
    modifier: Modifier,
    actions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
    centered: @Composable ColumnScope.() -> Unit,
) -> Unit

/** 알림 단계 slot. 012 알림 안내는 [ReminderFrame]으로 화면 틀을 받아 그 안에 그린다. 결과는 onDone·onSkip으로 넘긴다. */
typealias ReminderContent = @Composable (onDone: () -> Unit, onSkip: () -> Unit, frame: ReminderFrame) -> Unit

/**
 * 알림 단계(T051). 화면은 012 [reminderContent]가 그리고, 002는 화면 틀과 결과 저장·완료 처리를 맡는다.
 * 완료를 저장하면 [onCompleted]로 앱에 다음 화면을 맡기고, 완료 조건에서 빠진 값이 있으면 [onMissingStep]으로 그 단계로 보낸다.
 * 012 화면은 이 단계가 넘기는 [ReminderFrame] 안에 그려서 질문 1~3과 같은 진행 막대·디오라마·뒤로 키를 갖는다(019 FR-010).
 */
@Composable
fun ReminderRoute(
    viewModel: ReminderStepViewModel,
    reminderContent: ReminderContent,
    onCompleted: () -> Unit,
    onMissingStep: (OnboardingStep) -> Unit = {},
    onBack: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) {
        viewModel.completed.collect { onCompleted() }
    }
    LaunchedEffect(viewModel) {
        viewModel.backToStep.collect(onMissingStep)
    }
    val failed = state.failed
    val frame: ReminderFrame = { frameModifier, actions, content, centered ->
        OnboardingFrame(
            step = OnboardingStep.REMINDER,
            scene = FirstRunScene.REMINDER,
            bottomBar = actions,
            modifier = frameModifier,
            onBack = onBack,
            centered = {
                centered()
                if (failed) OnboardingNotice(stringResource(R.string.onboarding_complete_failed))
            },
            content = content,
        )
    }
    reminderContent(viewModel::onDone, viewModel::onSkip, frame)
}

object ReminderTestTags {
    const val SWITCH = "onboarding_reminder_switch"
    const val TIME = "onboarding_reminder_time"
    const val EVERY_DAY = "onboarding_reminder_every_day"
    const val NEED_DAY = "onboarding_reminder_need_day"
    const val NEXT = "onboarding_reminder_next"
    const val SKIP = "onboarding_reminder_skip"

    fun day(index: Int) = "onboarding_reminder_day_$index"
}

// 월요일부터 일요일까지 요일 이름.
private val DAY_NAMES =
    listOf(
        R.string.onboarding_reminder_monday,
        R.string.onboarding_reminder_tuesday,
        R.string.onboarding_reminder_wednesday,
        R.string.onboarding_reminder_thursday,
        R.string.onboarding_reminder_friday,
        R.string.onboarding_reminder_saturday,
        R.string.onboarding_reminder_sunday,
    )

private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = 24 * MINUTES_PER_HOUR
private const val NOON_HOURS = 12

/**
 * 온보딩 알림 단계 화면(Figma 210). 012 알림 화면이 붙기 전까지 [reminderContent] 자리에 그리는 테스트용 화면이다.
 * 켜기·시간·요일은 이 화면 안 상태로만 바뀌고 저장하지 않는다. 요일을 하나도 고르지 않으면 켤 수 없다.
 * "다음"은 [onDone], "건너뛰기"는 [onSkip]으로 002 완료 처리에 넘긴다. 알림 단계에서는 [ReminderRoute]의 [frame] 안에 그린다.
 */
@Composable
fun ReminderScreen(
    onDone: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    initialEnabled: Boolean = false,
    initialDays: Set<Int> = emptySet(),
    frame: ReminderFrame = { frameModifier, actions, content, centered ->
        OnboardingFrame(
            step = OnboardingStep.REMINDER,
            scene = FirstRunScene.REMINDER,
            bottomBar = actions,
            modifier = frameModifier,
            onBack = onBack,
            centered = centered,
            content = content,
        )
    },
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    var enabled by rememberSaveable { mutableStateOf(initialEnabled && initialDays.isNotEmpty()) }
    var days by rememberSaveable { mutableStateOf(initialDays.toList()) }
    var minutes by rememberSaveable { mutableIntStateOf(FirstRunDemo.REMINDER_HOUR * MINUTES_PER_HOUR + FirstRunDemo.REMINDER_MINUTE) }
    frame(
        modifier,
        {
            OnboardingNextButton(enabled = true, tag = ReminderTestTags.NEXT, onClick = onDone)
            LearnRunTextLink(
                text = stringResource(R.string.onboarding_reminder_skip),
                onClick = onSkip,
                color = colors.textSecondary,
                modifier = Modifier.testTag(ReminderTestTags.SKIP),
            )
        },
        {
            FirstRunReminderBell(text = timeText(minutes), modifier = Modifier.enterUp()) {
                OnboardingHeading(
                    title = stringResource(R.string.onboarding_reminder_title),
                    message = stringResource(R.string.onboarding_reminder_description),
                )
            }
        },
    ) {
        LearnRunCard(
            Modifier.fillMaxWidth().enterUp(delayMillis = LearnRunTheme.motion.staggerMillis),
            contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.xs, bottom = spacing.lg),
        ) {
            Column {
                ReminderRow(DesignR.drawable.ic_lucide_bell, stringResource(R.string.onboarding_reminder_switch)) {
                    LearnRunSwitch(
                        checked = enabled,
                        onCheckedChange = { on -> enabled = on && days.isNotEmpty() },
                        modifier = Modifier.testTag(ReminderTestTags.SWITCH),
                    )
                }
                HorizontalDivider(color = colors.line)
                ReminderRow(DesignR.drawable.ic_lucide_alarm_clock, stringResource(R.string.onboarding_reminder_time)) {
                    TimeButton(minutes = minutes, onClick = { minutes = (minutes + FirstRunDemo.REMINDER_STEP_MINUTES) % MINUTES_PER_DAY })
                }
                HorizontalDivider(color = colors.line)
                Spacer(Modifier.height(spacing.section))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.onboarding_reminder_days),
                        style = LearnRunTheme.typography.title,
                        color = colors.textPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    LearnRunChoiceChip(
                        text = stringResource(R.string.onboarding_reminder_every_day),
                        selected = days.size == DAY_NAMES.size,
                        onClick = { days = if (days.size == DAY_NAMES.size) emptyList() else DAY_NAMES.indices.toList() },
                        modifier = Modifier.testTag(ReminderTestTags.EVERY_DAY),
                    )
                }
                Spacer(Modifier.height(spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
                    DAY_NAMES.forEachIndexed { index, name ->
                        LearnRunChoiceChip(
                            text = stringResource(name),
                            selected = index in days,
                            onClick = {
                                days = if (index in days) days - index else days + index
                                if (days.isEmpty()) enabled = false
                            },
                            modifier = Modifier.weight(1f).testTag(ReminderTestTags.day(index)),
                        )
                    }
                }
                AnimatedVisibility(
                    visible = days.isEmpty(),
                    enter = expandVertically(LearnRunTheme.motion.medium.tween()) + fadeIn(LearnRunTheme.motion.medium.tween()),
                    exit = shrinkVertically(LearnRunTheme.motion.medium.tween()) + fadeOut(LearnRunTheme.motion.short.tween()),
                ) {
                    NeedDayNote(Modifier.padding(top = spacing.section))
                }
            }
        }
    }
}

/** 알림 카드 한 줄: 옅은 아이콘 타일, 이름, 오른쪽 조작. */
@Composable
private fun ReminderRow(
    @DrawableRes icon: Int,
    label: String,
    trailing: @Composable () -> Unit,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = LearnRunTheme.sizes.settingsRow),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunSoftIconTile(icon = icon, background = colors.surfaceTint, lip = colors.cardLip, tint = colors.primaryText)
        Text(text = label, style = LearnRunTheme.typography.title, color = colors.textPrimary, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** 알림 시각 키. 누르면 [FirstRunDemo.REMINDER_STEP_MINUTES]만큼 늦춘다(테스트용, 시각 고르기는 012가 붙인다). */
@Composable
private fun TimeButton(
    minutes: Int,
    onClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.segmentOption
    Row(
        modifier =
            Modifier
                .clip(shape)
                .background(colors.field)
                .border(LearnRunTheme.sizes.fieldBorder, colors.keyLip, shape)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .padding(horizontal = LearnRunTheme.spacing.md)
                .testTag(ReminderTestTags.TIME),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val short = LearnRunTheme.motion.short
        AnimatedContent(
            targetState = timeText(minutes),
            transitionSpec = { fadeIn(short.tween()) togetherWith fadeOut(short.tween()) },
            label = "reminderTime",
        ) { text ->
            Text(text = text, style = LearnRunTheme.typography.title, color = colors.textPrimary)
        }
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_chevron_down),
            contentDescription = null,
            tint = colors.textSecondary,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
    }
}

/** 자정부터 센 [minutes]를 "오전 7:00"처럼 쓴다. */
@Composable
private fun timeText(minutes: Int): String {
    val hour = minutes / MINUTES_PER_HOUR
    val half = stringResource(if (hour < NOON_HOURS) R.string.onboarding_reminder_am else R.string.onboarding_reminder_pm)
    val clockHour = (hour % NOON_HOURS).let { if (it == 0) NOON_HOURS else it }
    return stringResource(R.string.onboarding_reminder_time_value, half, clockHour, minutes % MINUTES_PER_HOUR)
}

/** 요일을 고르지 않았을 때 켜려면 요일이 필요하다는 안내 띠. */
@Composable
private fun NeedDayNote(modifier: Modifier = Modifier) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.segmentOption
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.warningLip)
                .padding(bottom = LearnRunTheme.elevation.option.lip)
                .clip(shape)
                .background(colors.warningBackground)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.sm)
                .testTag(ReminderTestTags.NEED_DAY),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_info),
            contentDescription = null,
            tint = colors.warningText,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
        Text(
            text = stringResource(R.string.onboarding_reminder_need_day),
            style = LearnRunTheme.typography.labelSmall,
            color = colors.warningText,
        )
    }
}

@Preview(name = "알림 · 꺼짐 · 요일 없음", widthDp = 390, heightDp = 844)
@Composable
private fun ReminderScreenPreview() {
    LearnRunTheme { ReminderScreen(onDone = {}, onSkip = {}, onBack = {}) }
}

@Preview(name = "알림 · 켜짐 · 평일", widthDp = 390, heightDp = 844)
@Composable
private fun ReminderScreenOnPreview() {
    LearnRunTheme { ReminderScreen(onDone = {}, onSkip = {}, onBack = {}, initialEnabled = true, initialDays = setOf(0, 1, 2, 3, 4)) }
}
