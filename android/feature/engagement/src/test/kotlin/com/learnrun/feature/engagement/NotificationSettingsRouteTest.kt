package com.learnrun.feature.engagement

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.NotificationSettingsRepository
import com.learnrun.core.domain.engagement.NotificationSettingsView
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.feature.engagement.settings.NotificationSettingsRoute
import com.learnrun.feature.engagement.settings.NotificationSettingsTestTags
import com.learnrun.feature.engagement.settings.NotificationSettingsViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalTime

/** 실제 route의 요일·매일 콜백이 OS 권한 요청으로 연결되는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class NotificationSettingsRouteTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var permissionRequests = 0

    @Test
    fun `요일 선택은 자동으로 켜고 추가 요일 선택은 권한을 다시 묻지 않는다`() {
        show(granted = true)
        compose.onNodeWithTag(NotificationSettingsTestTags.day(2)).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).assertIsOn()
        compose.onNodeWithTag(NotificationSettingsTestTags.day(4)).performClick()
        compose.runOnIdle { assertEquals(1, permissionRequests) }
        compose.onNodeWithTag(NotificationSettingsTestTags.day(2)).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.day(4)).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).assertIsOff()
        compose.onNodeWithTag(NotificationSettingsTestTags.EVERY_DAY).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).assertIsOn()
        compose.runOnIdle { assertEquals(2, permissionRequests) }
    }

    @Test
    fun `스위치로 끈 후 요일을 누르면 선택을 유지하고 권한 요청 경로로 다시 켠다`() {
        show(granted = false)
        compose.onNodeWithTag(NotificationSettingsTestTags.day(2)).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.day(4)).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).assertIsOff()
        compose.onNodeWithTag(NotificationSettingsTestTags.day(2)).assertIsSelected().performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).assertIsOn()
        compose.onNodeWithTag(NotificationSettingsTestTags.day(2)).assertIsSelected()
        compose.onNodeWithTag(NotificationSettingsTestTags.day(4)).assertIsSelected()
        compose.onNodeWithText("알림 권한이 없어 지금은 보내지 못해요").assertExists()
        compose.runOnIdle { assertEquals(2, permissionRequests) }
    }

    @Test
    fun `매일 선택으로 켠 뒤 권한을 거절하면 켜짐과 권한 안내를 함께 보인다`() {
        show(granted = false)
        compose.onNodeWithTag(NotificationSettingsTestTags.EVERY_DAY).performClick()
        compose.onNodeWithTag(NotificationSettingsTestTags.TOGGLE).assertIsOn()
        compose.onNodeWithText("알림 권한이 없어 지금은 보내지 못해요").assertExists()
        compose.runOnIdle { assertEquals(1, permissionRequests) }
    }

    private fun show(granted: Boolean) {
        val repository =
            object : NotificationSettingsRepository {
                val view = MutableStateFlow(NotificationSettingsView(false, null, emptySet(), true, null, null, true, null))

                override fun observe() = view

                override suspend fun save(
                    enabled: Boolean,
                    time: LocalTime?,
                    days: Set<Int>,
                ): DomainResult<Unit> {
                    view.value =
                        view.value.copy(
                            enabled = enabled,
                            time = time,
                            days = days,
                            blockedReason = if (granted) null else ReminderBlockedReason.NO_PERMISSION,
                        )
                    return DomainResult.Success(Unit)
                }

                override suspend fun refreshFromServer(): DomainResult<Unit> = DomainResult.Success(Unit)
            }
        val scheduler =
            object : ReminderScheduler {
                override suspend fun reschedule(reason: RescheduleReason) = Unit

                override suspend fun cancelAll() = Unit
            }
        val model = NotificationSettingsViewModel(repository, scheduler)
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            permissionRequests += 1
                            dispatchResult(requestCode, granted)
                        }
                    }
            }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                LearnRunTheme(darkTheme = false) {
                    NotificationSettingsRoute(model, onBack = {})
                }
            }
        }
    }
}
