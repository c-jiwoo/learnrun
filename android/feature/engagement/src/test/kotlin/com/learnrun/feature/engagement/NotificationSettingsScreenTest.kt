package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderPreview
import com.learnrun.feature.engagement.settings.NotificationSettingsScreen
import com.learnrun.feature.engagement.settings.NotificationSettingsTestTags
import com.learnrun.feature.engagement.settings.NotificationSettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// T063: 알림 설정 화면(시안 182~185:2). 첫 진입 꺼짐·요일 미선택·07:00, "매일", 다음 알림, 미리보기, 권한·목표 달성 안내, 기기 선택 UI 없음(FR-020·FR-021·FR-026).
@RunWith(RobolectricTestRunner::class)
// 시안(390x844)처럼 세로가 긴 화면에서 본다. 기본 크기는 아래 카드가 스크롤 밖으로 밀린다.
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class NotificationSettingsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("Asia/Seoul")
    private val tuesday = LocalDate.parse("2026-10-20")
    private val events = mutableListOf<String>()

    @Test
    fun `첫 진입은 꺼짐 요일 미선택이고 시간 선택기는 오전 7시를 보인다`() {
        show(NotificationSettingsUiState.initial())

        composeRule.onNodeWithText("오전 7:00").assertIsDisplayed()
        composeRule.onNodeWithText("꺼져 있어요. 요일을 고르면 알림이 켜져요").assertDoesNotExist()
        composeRule.onNodeWithTag(NotificationSettingsTestTags.PREVIEW).assertDoesNotExist()
        composeRule.onNodeWithTag(NotificationSettingsTestTags.NEXT).assertDoesNotExist()
    }

    @Test
    fun `매일과 요일을 누르면 그 값을 넘긴다`() {
        show(NotificationSettingsUiState.initial())

        composeRule.onNodeWithTag(NotificationSettingsTestTags.EVERY_DAY).performClick()
        composeRule.onNodeWithTag(NotificationSettingsTestTags.day(2)).performClick()

        assertEquals(listOf("everyDay", "day:2"), events)
    }

    @Test
    fun `꺼져도 기존 선택 요일을 표시하고 다시 켜기 위해 누를 수 있다`() {
        show(NotificationSettingsUiState.initial().copy(days = setOf(2, 4)))

        composeRule.onNodeWithText("꺼져 있어요. 스위치나 요일을 누르면 기존 설정으로 켜져요").assertDoesNotExist()
        composeRule
            .onNodeWithTag(NotificationSettingsTestTags.DAYS)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "러닝 알림 꺼짐"))
        composeRule
            .onNodeWithTag(NotificationSettingsTestTags.day(2))
            .assertIsSelected()
            .assertIsEnabled()
            .performClick()
        composeRule.onNodeWithTag(NotificationSettingsTestTags.day(6)).assertIsNotSelected().assertIsEnabled()
        composeRule.onNodeWithTag(NotificationSettingsTestTags.EVERY_DAY).assertIsEnabled()
        composeRule.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).performClick()
        assertEquals(listOf("day:2", "enabled:true"), events)
    }

    @Test
    fun `켜져 있으면 다음 알림과 이렇게 와요 미리보기를 보인다`() {
        val next = ZonedDateTime.of(tuesday, LocalTime.of(19, 0), zone)
        show(
            NotificationSettingsUiState.initial().copy(
                enabled = true,
                time = LocalTime.of(19, 0),
                days = setOf(2, 4, 6),
                nextAt = next,
                preview = ReminderPreview(tuesday, LocalTime.of(19, 0), "오늘은 기록 유지 러닝 날이에요", "한 달 전 오늘은 2.1km를 15분 달렸어요"),
            ),
        )

        composeRule.onNodeWithText("다음 알림: 화요일 오후 7:00").assertIsDisplayed()
        composeRule.onNodeWithTag(NotificationSettingsTestTags.PREVIEW).assertIsDisplayed()
        composeRule.onNodeWithText("이렇게 와요 · 10월 20일 화요일").assertIsDisplayed()
        composeRule.onNodeWithText("오늘은 기록 유지 러닝 날이에요").assertIsDisplayed()
        composeRule.onNodeWithText("한 달 전 오늘은 2.1km를 15분 달렸어요").assertIsDisplayed()
    }

    @Test
    fun `권한이 없으면 안내와 허용 버튼을 보이고 누르면 OS 설정을 연다`() {
        show(
            NotificationSettingsUiState.initial().copy(
                enabled = true,
                days = setOf(2),
                blockedReason = ReminderBlockedReason.NO_PERMISSION,
            ),
        )

        composeRule.onNodeWithTag(NotificationSettingsTestTags.PERMISSION_BANNER).assertIsDisplayed()
        composeRule.onNodeWithText("알림 권한이 없어 지금은 보내지 못해요").assertIsDisplayed()
        composeRule.onNodeWithText("알림 권한 허용하기").performClick()

        assertEquals(listOf("openNotificationSettings"), events)
    }

    @Test
    fun `이번 주 목표를 채웠으면 그 사실과 다음 주 알림을 안내한다`() {
        val next = ZonedDateTime.of(tuesday.plusWeeks(1), LocalTime.of(19, 0), zone)
        show(
            NotificationSettingsUiState.initial().copy(
                enabled = true,
                time = LocalTime.of(19, 0),
                days = setOf(2),
                nextAt = next,
                blockedReason = ReminderBlockedReason.WEEK_DONE,
            ),
        )

        composeRule.onNodeWithText("이번 주 목표를 채워 알림을 쉬어요").assertIsDisplayed()
        composeRule.onNodeWithText("다음 알림: 화요일 오후 7:00").assertIsDisplayed()
    }

    @Test
    fun `요일 없이 켜려 하면 하루 이상 고르라고 안내한다`() {
        show(NotificationSettingsUiState.initial().copy(daysRequired = true))

        composeRule.onNodeWithText("켜려면 요일을 하루 이상 골라 주세요").assertIsDisplayed()
    }

    @Test
    fun `다른 기기에서 받는 중이어도 기기 선택 UI는 없다`() {
        show(
            NotificationSettingsUiState.initial().copy(
                enabled = true,
                days = setOf(2),
                blockedReason = ReminderBlockedReason.NOT_NOTIFICATION_DEVICE,
            ),
        )

        composeRule.onNodeWithText("이 기기로 받기").assertDoesNotExist()
    }

    @Test
    fun `온오프와 다음 예정 갱신으로 시간과 요일 카드가 위아래로 튀지 않는다`() {
        val next = ZonedDateTime.of(tuesday, LocalTime.of(19, 0), zone)
        val state = mutableStateOf(NotificationSettingsUiState.initial().copy(enabled = true, days = setOf(2), nextAt = next))
        show { state.value }
        val timeTop =
            composeRule
                .onNodeWithTag(NotificationSettingsTestTags.TIME)
                .fetchSemanticsNode()
                .boundsInRoot.top
        val dayTop =
            composeRule
                .onNodeWithTag(NotificationSettingsTestTags.day(2))
                .fetchSemanticsNode()
                .boundsInRoot.top
        composeRule.runOnIdle { state.value = state.value.copy(enabled = false, nextAt = null) }
        assertEquals(
            timeTop,
            composeRule
                .onNodeWithTag(NotificationSettingsTestTags.TIME)
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )
        assertEquals(
            dayTop,
            composeRule
                .onNodeWithTag(NotificationSettingsTestTags.day(2))
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )
        composeRule.runOnIdle { state.value = state.value.copy(enabled = true) }
        assertEquals(
            timeTop,
            composeRule
                .onNodeWithTag(NotificationSettingsTestTags.TIME)
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )
        composeRule.runOnIdle { state.value = state.value.copy(nextAt = next) }
        assertEquals(
            timeTop,
            composeRule
                .onNodeWithTag(NotificationSettingsTestTags.TIME)
                .fetchSemanticsNode()
                .boundsInRoot.top,
            1f,
        )
    }

    private fun show(state: NotificationSettingsUiState) = show { state }

    private fun show(state: () -> NotificationSettingsUiState) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                NotificationSettingsScreen(
                    state = state(),
                    onEnabledChange = { events += "enabled:$it" },
                    onTimeClick = { events += "time" },
                    onDayToggle = { events += "day:$it" },
                    onEveryDay = { events += "everyDay" },
                    onOpenNotificationSettings = { events += "openNotificationSettings" },
                    onOpenExactAlarmSettings = { events += "openExactAlarm" },
                    onBack = { events += "back" },
                )
            }
        }
    }
}
