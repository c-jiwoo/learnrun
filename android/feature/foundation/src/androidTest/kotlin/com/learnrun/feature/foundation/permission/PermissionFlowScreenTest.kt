package com.learnrun.feature.foundation.permission

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.PermissionState
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.feature.foundation.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.ZoneId

// T101. OS 권한 dialog 대신 가짜 launcher가 미리 정한 결과를 돌려준다.
@RunWith(AndroidJUnit4::class)
class PermissionFlowScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val provider = FakePermissionStateProvider(FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul")))
    private val launched = mutableListOf<PermissionAction>()
    private var finished = false

    private fun string(
        @StringRes id: Int,
    ) = composeRule.activity.getString(id)

    /** [respond]가 OS 상태를 바꾸고 다시 물을 수 있는지를 돌려준다. */
    private fun setFlow(respond: (PermissionAction) -> Boolean? = { true }) {
        val viewModel = PermissionFlowViewModel(provider)
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                PermissionFlowRoute(
                    viewModel = viewModel,
                    onFinished = { finished = true },
                    launcherFactory = { onResult ->
                        PermissionActionLauncher { action ->
                            launched += action
                            onResult(action, respond(action))
                        }
                    },
                )
            }
        }
    }

    private fun grant(transform: (PermissionState) -> PermissionState) = provider.updateOs(transform)

    // 설명 화면에 세 권한의 쓰임새가 보인다(AS1).
    @Test
    fun explainScreenShowsThreeUsages() {
        setFlow()

        listOf(
            R.string.permission_location_title,
            R.string.permission_location_body,
            R.string.permission_activity_title,
            R.string.permission_activity_body,
            R.string.permission_notification_title,
            R.string.permission_notification_body,
        ).forEach { composeRule.onNodeWithText(string(it)).performScrollTo().assertIsDisplayed() }
    }

    // 위치 거절 안내·재요청·OS 설정·다음 단계(AS3·AS4). 버튼은 상태에 따라 하나만 보인다.
    @Test
    fun locationDeniedShowsGuideRetrySettingsAndNext() {
        var canAskAgain = true
        setFlow { action -> if (action == PermissionAction.RequestForegroundLocation) canAskAgain else true }

        composeRule.onNodeWithTag(PermissionTestTags.CONTINUE).performClick()

        composeRule.onNodeWithText(string(R.string.permission_location_denied_title)).assertIsDisplayed()
        composeRule.onNodeWithTag(PermissionTestTags.RETRY_LOCATION).assertIsDisplayed()
        composeRule.onNodeWithTag(PermissionTestTags.OPEN_SETTINGS).assertDoesNotExist()

        // 다시 묻지 않음 상태가 되면 설정으로 가는 버튼과 설정 경로 안내만 남는다.
        canAskAgain = false
        composeRule.onNodeWithTag(PermissionTestTags.RETRY_LOCATION).performClick()
        composeRule.onNodeWithText(string(R.string.permission_location_blocked_body)).assertIsDisplayed()
        composeRule.onNodeWithTag(PermissionTestTags.RETRY_LOCATION).assertDoesNotExist()
        composeRule.onNodeWithTag(PermissionTestTags.OPEN_SETTINGS).performClick()
        assertEquals(PermissionAction.OpenAppSettings, launched.last())

        composeRule.onNodeWithTag(PermissionTestTags.NEXT).performClick()
        composeRule.waitForIdle()
        assertTrue(PermissionAction.RequestActivity in launched)
    }

    // 알림을 거절해도 배터리 안내로 간다(AS6).
    @Test
    fun notificationDeniedMovesToBatteryGuide() {
        grant { it.copy(location = LocationPermission.ALWAYS, activity = GrantState.GRANTED) }
        setFlow()

        composeRule.onNodeWithTag(PermissionTestTags.CONTINUE).performClick()
        composeRule.waitForIdle()

        assertEquals(listOf(PermissionAction.RequestNotification), launched)
        assertTrue(finished)
    }
}
