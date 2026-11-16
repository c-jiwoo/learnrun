package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.component.diorama.FIRST_RUN_REMINDER_BELL_TAG
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.EngagementValidationCodes
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.NotificationSettingsView
import com.learnrun.feature.engagement.onboarding.RunReminderPrompt
import com.learnrun.feature.engagement.onboarding.RunReminderPromptTestTags
import com.learnrun.feature.engagement.onboarding.RunReminderPromptViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

// T064: 002 온보딩 마지막 단계에 들어가는 012 알림 안내(contracts/android-interfaces.md "002 연결 계약", 시안 210:2).
@RunWith(RobolectricTestRunner::class)
// 시안(390x844)처럼 세로가 긴 화면에서 본다. 기본 크기는 아래 카드가 스크롤 밖으로 밀린다.
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class RunReminderPromptTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val repository = RecordingRepository()
    private var permissionRequests = 0
    private var done = 0
    private var skipped = 0

    @Test
    fun `제목은 spec 문구이고 처음에는 꺼짐 요일 미선택 오전 7시다`() {
        show()

        composeRule.onNodeWithText("러닝 알림을 받을까요?").assertIsDisplayed()
        composeRule.onNodeWithText("오전 7:00").assertIsDisplayed()
        // 스위치 이름은 제목과 겹치지 않게 "알림 받기"이고, 아무것도 안 했을 때는 요일 안내 띠가 없다.
        composeRule.onNodeWithText("알림 받기").assertIsDisplayed()
        composeRule.onNodeWithText("요일을 하루 이상 골라 주세요").assertDoesNotExist()
    }

    // 켜기 전 기본값(오전 7:00)이 정해진 알림처럼 보이지 않게, 꺼져 있을 때는 시각 말풍선을 띄우지 않는다.
    @Test
    fun `알림을 켰을 때만 시각 말풍선을 띄운다`() {
        show()

        composeRule.onNodeWithTag(FIRST_RUN_REMINDER_BELL_TAG, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag(RunReminderPromptTestTags.TOGGLE).performClick()
        composeRule.onNodeWithTag(FIRST_RUN_REMINDER_BELL_TAG, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag(RunReminderPromptTestTags.TOGGLE).performClick()
        composeRule.onNodeWithTag(FIRST_RUN_REMINDER_BELL_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `요일 없이 켜고 다음을 누르면 안내만 하고 저장하지 않는다`() {
        show()

        composeRule.onNodeWithTag(RunReminderPromptTestTags.TOGGLE).performClick()
        // 켜기만 해서는 띠가 뜨지 않고 "다음"을 눌렀을 때 뜬다.
        composeRule.onNodeWithText("요일을 하루 이상 골라 주세요").assertDoesNotExist()
        composeRule.onNodeWithTag(RunReminderPromptTestTags.NEXT).performClick()

        composeRule.onNodeWithText("요일을 하루 이상 골라 주세요").assertIsDisplayed()
        assertEquals(0, repository.saves.size)
        assertEquals(0, permissionRequests)
        assertEquals(0, done)
    }

    @Test
    fun `켜고 매일을 고르고 다음을 누르면 권한을 한 번 묻고 거절해도 켜짐으로 저장한 뒤 끝낸다`() {
        show(permissionGranted = false)

        composeRule.onNodeWithTag(RunReminderPromptTestTags.TOGGLE).performClick()
        composeRule.onNodeWithTag(RunReminderPromptTestTags.EVERY_DAY).performClick()
        composeRule.onNodeWithTag(RunReminderPromptTestTags.NEXT).performClick()
        composeRule.waitForIdle()

        assertEquals(1, permissionRequests)
        assertEquals(listOf(Triple(true, LocalTime.of(7, 0), (1..7).toSet())), repository.saves)
        assertEquals(1, done)
    }

    @Test
    fun `건너뛰기는 저장도 권한 요청도 하지 않는다`() {
        show()

        composeRule.onNodeWithTag(RunReminderPromptTestTags.SKIP).performClick()

        assertEquals(0, repository.saves.size)
        assertEquals(0, permissionRequests)
        assertEquals(1, skipped)
    }

    @Test
    fun `꺼진 채로 다음을 누르면 저장 없이 넘긴다`() {
        show()

        composeRule.onNodeWithTag(RunReminderPromptTestTags.NEXT).performClick()

        assertEquals(0, repository.saves.size)
        assertEquals(1, skipped)
    }

    @Test
    fun `저장이 실패하면 끝내지 않고 안내한다`() {
        repository.result = DomainResult.Failure(DomainError.Validation(EngagementValidationCodes.TIME_REQUIRED, "time"))
        show()

        composeRule.onNodeWithTag(RunReminderPromptTestTags.TOGGLE).performClick()
        composeRule.onNodeWithTag(RunReminderPromptTestTags.EVERY_DAY).performClick()
        composeRule.onNodeWithTag(RunReminderPromptTestTags.NEXT).performClick()
        composeRule.waitForIdle()

        assertEquals(0, done)
        composeRule.onNodeWithText("저장하지 못했어요. 다시 눌러 주세요").assertIsDisplayed()
    }

    private fun show(permissionGranted: Boolean = true) {
        val viewModel = RunReminderPromptViewModel(repository)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                RunReminderPrompt(
                    viewModel = viewModel,
                    requestNotificationPermission = { onResult ->
                        permissionRequests++
                        onResult(permissionGranted)
                    },
                    onDone = { done++ },
                    onSkip = { skipped++ },
                    // 002 화면 틀 대역. 내용 아래에 버튼 칸을 둔다(실제 틀은 feature/onboarding `ReminderRoute`가 넘긴다).
                    frame = { modifier, actions, content, centered ->
                        Column(modifier) {
                            content()
                            centered()
                            actions()
                        }
                    },
                )
            }
        }
    }

    private class RecordingRepository : NotificationSettingsRepository {
        val saves = mutableListOf<Triple<Boolean, LocalTime?, Set<Int>>>()
        var result: DomainResult<Unit> = DomainResult.Success(Unit)

        override fun observe(): Flow<NotificationSettingsView> = emptyFlow()

        override suspend fun save(
            enabled: Boolean,
            time: LocalTime?,
            days: Set<Int>,
        ): DomainResult<Unit> {
            saves += Triple(enabled, time, days)
            return result
        }

        override suspend fun refreshFromServer(): DomainResult<Unit> = DomainResult.Success(Unit)
    }
}
