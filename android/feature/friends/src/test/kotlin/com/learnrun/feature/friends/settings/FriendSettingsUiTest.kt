package com.learnrun.feature.friends.settings

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.friends.Friend
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.feature.friends.FakeFriendRepository
import com.learnrun.feature.friends.FakeFriendRepository.Companion.NOW
import com.learnrun.feature.friends.FakeFriendRepository.Companion.id
import com.learnrun.feature.friends.FriendsTestProfiles
import com.learnrun.feature.friends.home.FriendsHomeRoute
import com.learnrun.feature.friends.home.FriendsHomeViewModel
import com.learnrun.feature.friends.prompt.FIRST_FRIEND_PROMPT_TAG
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T060: 설정 > 친구 기본값·토글 저장·권한 안내와, 친구 탭의 첫 친구 질문이 한 번만 뜨는지 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendSettingsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val profiles = FriendsTestProfiles.profiles()
    private val permissions = FakePermissionStateProvider(FriendsTestProfiles.clock)
    private val friends = FakeFriendRepository(FriendsHome.EMPTY.copy(friends = listOf(Friend(id(101), "민지", NOW))))

    @Test
    fun `기본값과 토글 저장, 권한 안내, 첫 친구 질문 한 번`() {
        // 알림 권한 거부 상태로 시작한다.
        val settings = FriendSettingsViewModel(friends, profiles, permissions) { true }
        val home = FriendsHomeViewModel(friends, profiles, FriendsTestProfiles.clock)
        var screen by mutableStateOf("settings")
        compose.setContent {
            LearnRunTheme {
                if (screen == "settings") {
                    FriendSettingsRoute(viewModel = settings, onBack = {}, onOpenBlocks = {})
                } else {
                    FriendsHomeRoute(
                        viewModel = home,
                        onAddFriend = {},
                    )
                }
            }
        }

        compose.onNodeWithTag(FriendSettingsTestTags.SHARE).assertIsOff()
        compose.onNodeWithTag(FriendSettingsTestTags.RECEIVE).assertIsOn()
        compose.onNodeWithTag(FriendSettingsTestTags.BLOCKED).assertExists()
        compose.onNodeWithText("알림 설정 열기").assertExists()

        compose.onNodeWithTag(FriendSettingsTestTags.RECEIVE).performClick()
        compose.waitForIdle()
        assertEquals(false, runBlocking { profiles.observe().first().friendNotificationReceive })

        permissions.updateOs { it.copy(notification = GrantState.GRANTED) }
        settings.resume()
        compose.waitForIdle()
        compose.onNodeWithTag(FriendSettingsTestTags.BLOCKED).assertDoesNotExist()

        // 친구 탭에 들어가면 첫 친구 질문이 뜨고, 답한 뒤 다시 들어와도 뜨지 않는다.
        compose.runOnIdle { screen = "home" }
        compose.onNodeWithTag(FIRST_FRIEND_PROMPT_TAG).assertExists()
        compose.onNodeWithText("알릴게요").performClick()
        compose.onNodeWithTag(FIRST_FRIEND_PROMPT_TAG).assertDoesNotExist()
        assertTrue(runBlocking { profiles.observe().first().friendNotificationPublic })

        compose.runOnIdle { screen = "settings" }
        compose.onNodeWithTag(FriendSettingsTestTags.SHARE).assertIsOn()
        compose.runOnIdle { screen = "home" }
        compose.waitForIdle()
        compose.onNodeWithTag(FIRST_FRIEND_PROMPT_TAG).assertDoesNotExist()
    }
}
