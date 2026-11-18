package com.learnrun.app.debug

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunStepProgress
import com.learnrun.core.designsystem.component.diorama.FirstRunReminderBell
import com.learnrun.core.designsystem.component.diorama.FirstRunScaffold
import com.learnrun.core.designsystem.component.diorama.FirstRunScene
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderPreview
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.feature.engagement.home.HomeEngagementBar
import com.learnrun.feature.engagement.home.WeeklyGoalCard
import com.learnrun.feature.engagement.onboarding.RunReminderPromptActions
import com.learnrun.feature.engagement.onboarding.RunReminderPromptCard
import com.learnrun.feature.engagement.onboarding.RunReminderPromptHeading
import com.learnrun.feature.engagement.onboarding.RunReminderPromptUiState
import com.learnrun.feature.engagement.settings.NotificationSettingsScreen
import com.learnrun.feature.engagement.settings.NotificationSettingsUiState
import com.learnrun.feature.foundation.watch.HealthPermissionUi
import com.learnrun.feature.foundation.watch.WatchSettingsAction
import com.learnrun.feature.foundation.watch.WatchSettingsScreen
import com.learnrun.feature.foundation.watch.WatchSettingsUiState
import com.learnrun.prototype.PrototypeState
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR
import com.learnrun.feature.onboarding.R as OnboardingR

// 012 알림·보상과 013 워치 화면. 상태를 받는 화면에 가짜 상태를 넣어 띄운다. 조작은 화면 안 상태로만 바뀐다.

private val seoul = ZoneId.of("Asia/Seoul")

// Figma 화면의 오늘(목요일)과 화·목·토 오전 7시 알림.
private val figmaThursday = LocalDate.of(2026, 10, 22)
private val figmaTime = LocalTime.of(7, 0)
private val tueThuSat = setOf(2, 4, 6)

private val reminderOn =
    NotificationSettingsUiState.initial().copy(
        enabled = true,
        time = figmaTime,
        days = tueThuSat,
        nextAt = ZonedDateTime.of(figmaThursday, figmaTime, seoul),
        preview = ReminderPreview(figmaThursday, figmaTime, "오늘은 기록 유지 달리기 날이에요", "한 달 전 오늘은 2.1km를 달렸어요"),
    )

/** 설정 > 달리기 알림(182~185:2). */
internal fun runReminderStates(): List<PrototypeState> =
    listOf(
        reminder("꺼짐 (182:2)", NotificationSettingsUiState.initial()),
        reminder("화·목·토 켬 (183:2)", reminderOn),
        reminder("요일 없이 켜려 함 (184:2)", NotificationSettingsUiState.initial().copy(daysRequired = true)),
        reminder(
            "알림 권한 없음 (185:2)",
            reminderOn.copy(blockedReason = ReminderBlockedReason.NO_PERMISSION, nextAt = null, preview = null),
        ),
        reminder("이번 주 목표 채움", reminderOn.copy(blockedReason = ReminderBlockedReason.WEEK_DONE)),
        reminder("정시 알람 꺼짐", reminderOn.copy(exactAllowed = false)),
    )

private fun reminder(
    name: String,
    initial: NotificationSettingsUiState,
) = PrototypeState(name) { onExit ->
    AppFrame { modifier ->
        var state by remember { mutableStateOf(initial) }
        NotificationSettingsScreen(
            state = state,
            onEnabledChange = { on ->
                state = if (on && state.days.isEmpty()) state.copy(daysRequired = true) else state.copy(enabled = on, daysRequired = false)
            },
            onTimeClick = {},
            onDayToggle = { day -> state = state.copy(days = state.days.toggle(day), daysRequired = false) },
            onEveryDay = { state = state.copy(days = (1..7).toSet(), daysRequired = false) },
            onOpenNotificationSettings = {},
            onOpenExactAlarmSettings = {},
            onBack = onExit,
            modifier = modifier,
        )
    }
}

/** 설정 > 연결(187:2). 연결 키는 화면 안 상태로만 연결됨으로 바꾼다. */
internal fun watchStates(): List<PrototypeState> =
    listOf(
        watch("연결 안 됨 (187:2)", WatchSettingsUiState(WatchSetupIssue.NOT_LINKED, HealthPermissionUi.DENIED, HealthPermissionUi.DENIED)),
        watch("연결됨", WatchSettingsUiState(null, HealthPermissionUi.GRANTED, HealthPermissionUi.GRANTED)),
        watch("워치 앱 없음", WatchSettingsUiState(WatchSetupIssue.APP_NOT_INSTALLED, HealthPermissionUi.DENIED, HealthPermissionUi.DENIED)),
        watch("Health Connect 권한 없음", WatchSettingsUiState(null, HealthPermissionUi.DENIED, HealthPermissionUi.DENIED)),
    )

private fun watch(
    name: String,
    initial: WatchSettingsUiState,
) = PrototypeState(name) { onExit ->
    AppFrame { modifier ->
        var state by remember { mutableStateOf(initial) }
        WatchSettingsScreen(
            state = state,
            onAction = { action ->
                when (action) {
                    WatchSettingsAction.Back -> onExit()
                    WatchSettingsAction.Connect -> state = state.copy(issue = null)
                    WatchSettingsAction.Disconnect -> state = state.copy(issue = WatchSetupIssue.NOT_LINKED)
                    else -> Unit
                }
            },
            modifier = modifier,
        )
    }
}

private val bellTime = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN)

/**
 * 온보딩 마지막 단계 알림 안내(210:2). 진행 표시·뒤로·디오라마는 002 화면 틀 몫이라 첫 실행 틀로 대신 그리고,
 * 그 안에 012 [RunReminderPromptHeading]·[RunReminderPromptCard]·[RunReminderPromptActions]를 앱과 같은 칸에 넣는다. [initial] 기본값은 처음 연 상태(꺼짐·요일 없음)다.
 */
internal fun reminderPromptState(
    name: String,
    initial: RunReminderPromptUiState = RunReminderPromptUiState(),
) = screenState(name) { modifier ->
    var state by remember { mutableStateOf(initial) }
    FirstRunScaffold(
        scene = FirstRunScene.REMINDER,
        modifier = modifier,
        topBar = {
            LearnRunRoundIconButton(
                DesignR.drawable.ic_lucide_chevron_left,
                stringResource(OnboardingR.string.onboarding_back),
                onClick = {},
            )
            LearnRunStepProgress(
                total = PROMPT_STEPS,
                current = PROMPT_STEPS - 1,
                label = stringResource(OnboardingR.string.onboarding_progress, PROMPT_STEPS, PROMPT_STEPS),
                modifier = Modifier.weight(1f),
            )
        },
        bottomBar = { RunReminderPromptActions(saving = false, onNext = {}, onSkip = {}) },
        bottomBarInScroll = true,
        centered = {
            RunReminderPromptCard(
                state = state,
                onEnabledChange = { state = state.copy(enabled = it, daysRequired = false) },
                onTimeClick = {},
                onDayToggle = { day -> state = state.copy(days = state.days.toggle(day), daysRequired = false) },
                onEveryDay = { state = state.copy(days = (1..7).toSet(), daysRequired = false) },
            )
        },
    ) {
        FirstRunReminderBell(text = if (state.enabled) bellTime.format(state.time) else null) {
            RunReminderPromptHeading()
        }
    }
}

private const val PROMPT_STEPS = 5

/** 홈 위 줄(012 누적 XP·연속). 앱 NavHost처럼 004 홈 `topBarContent`에 넣는다. */
@Composable
internal fun HomeEngagementTop(
    totalXp: Int,
    streakWeeks: Int,
) {
    HomeEngagementBar(totalXp = totalXp, currentStreak = streakWeeks)
}

/** 홈 이번 주 목표 달성 카드(194:2). 목표를 채운 순간 연속이 늘어난 값이다(012 FR-007). */
@Composable
internal fun WeeklyGoalCardSample(
    streakWeeks: Int,
    completed: Int,
    frequency: Int,
) {
    var dismissed by remember { mutableStateOf(false) }
    if (dismissed) return
    WeeklyGoalCard(
        summary =
            StreakSummary(
                currentStreak = streakWeeks,
                bestStreak = streakWeeks,
                thisWeekCompleted = completed,
                thisWeekFrequency = frequency,
                thisWeekStart = LocalDate.of(2026, 10, 19),
                thisWeekSuccess = true,
                goalCardPending = true,
            ),
        reminderEnabled = true,
        onShown = {},
        onDismiss = { dismissed = true },
    )
}

private fun Set<Int>.toggle(day: Int): Set<Int> = if (day in this) this - day else this + day
