package com.learnrun.feature.friends.settings

import com.learnrun.core.domain.friends.Friend
import com.learnrun.core.domain.friends.FriendRequestDirection
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.feature.friends.FakeFriendRepository
import com.learnrun.feature.friends.FakeFriendRepository.Companion.CODE
import com.learnrun.feature.friends.FakeFriendRepository.Companion.NOW
import com.learnrun.feature.friends.FakeFriendRepository.Companion.id
import com.learnrun.feature.friends.FakeFriendRepository.Companion.request
import com.learnrun.feature.friends.FriendsTestProfiles
import com.learnrun.feature.friends.home.FriendsHomeViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * T055: 설정 > 친구 두 토글은 profile patch로 저장되고(오프라인에서도 바로 반영), 알림 권한·`friends` 채널이 꺼져 있으면 안내한다.
 * 첫 친구 질문은 수락 직후와 친구 탭 refresh 뒤 한 번만 묻고, 답은 질문 시각·공개 여부를 한 patch로 저장한다(research R9).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendSettingsViewModelTest {
    private val profiles = FriendsTestProfiles.profiles()
    private val permissions = FakePermissionStateProvider(FriendsTestProfiles.clock)
    private var channelEnabled = true
    private val noFriends = FakeFriendRepository(FriendsHome.EMPTY.copy(code = CODE))

    @BeforeEach
    fun main() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        permissions.updateOs { it.copy(notification = GrantState.GRANTED) }
    }

    @AfterEach
    fun reset() {
        Dispatchers.resetMain()
    }

    private fun settings() = FriendSettingsViewModel(noFriends, profiles, permissions) { channelEnabled }

    private fun home(repository: FakeFriendRepository) = FriendsHomeViewModel(repository, profiles, FriendsTestProfiles.clock)

    @Test
    fun `기본값은 알리기 꺼짐 받기 켜짐이고 토글은 profile에 바로 저장된다`() =
        runTest {
            val viewModel = settings()
            assertEquals(FriendSettingsState(sharePublic = false, receive = true), viewModel.state.first())

            viewModel.setSharePublic(true)
            viewModel.setReceive(false)

            val profile = profiles.observe().first()
            assertTrue(profile.friendNotificationPublic)
            assertFalse(profile.friendNotificationReceive)
            assertEquals(FriendSettingsState(sharePublic = true, receive = false), viewModel.state.first { it.sharePublic && !it.receive })
        }

    @Test
    fun `알림 권한이 없거나 friends 채널이 꺼져 있으면 수신 안내를 보인다`() =
        runTest {
            val viewModel = settings()
            viewModel.resume()
            assertFalse(viewModel.state.first().receiveBlocked)

            permissions.updateOs { it.copy(notification = GrantState.DENIED) }
            viewModel.resume()
            assertTrue(viewModel.state.first { it.receiveBlocked }.receiveBlocked)

            permissions.updateOs { it.copy(notification = GrantState.GRANTED) }
            channelEnabled = false
            viewModel.resume()
            assertTrue(viewModel.state.first().receiveBlocked)

            channelEnabled = true
            viewModel.resume()
            assertFalse(viewModel.state.first { !it.receiveBlocked }.receiveBlocked)
        }

    @Test
    fun `수락 직후 첫 친구 질문을 띄우고 답은 질문 시각과 공개를 한 번에 저장한다`() =
        runTest {
            val repository =
                FakeFriendRepository(FriendsHome.EMPTY.copy(incoming = listOf(request("민지", FriendRequestDirection.INCOMING, 1))))
            val viewModel = home(repository)
            assertFalse(viewModel.sharePrompt.value)

            repository.home.update { it.copy(incoming = emptyList(), friends = listOf(Friend(id(101), "민지", NOW))) }
            viewModel.accept(id(1))
            assertTrue(viewModel.sharePrompt.value)

            viewModel.answerSharePrompt(share = true)
            assertFalse(viewModel.sharePrompt.value)
            val profile = profiles.observe().first()
            assertEquals(NOW, profile.friendSharePromptedAt)
            assertTrue(profile.friendNotificationPublic)

            viewModel.refresh()
            assertFalse(viewModel.sharePrompt.value)
        }

    @Test
    fun `요청한 사람은 친구 탭 refresh 뒤에 묻고 나중에를 골라도 다시 묻지 않는다`() =
        runTest {
            val repository = FakeFriendRepository(FriendsHome.EMPTY.copy(friends = listOf(Friend(id(101), "민지", NOW))))
            val viewModel = home(repository)

            viewModel.refresh()
            assertTrue(viewModel.sharePrompt.value)
            viewModel.answerSharePrompt(share = false)

            val profile = profiles.observe().first()
            assertEquals(NOW, profile.friendSharePromptedAt)
            assertFalse(profile.friendNotificationPublic)
            viewModel.refresh()
            assertFalse(viewModel.sharePrompt.value)
        }

    @Test
    fun `친구가 없으면 묻지 않고 공개가 이미 켜져 있으면 시각만 채운다`() =
        runTest {
            home(noFriends).refresh()
            assertNull(profiles.observe().first().friendSharePromptedAt)

            profiles.patch(ProfilePatch(friendNotificationPublic = Patch.Set(true)))
            val viewModel = home(FakeFriendRepository(FriendsHome.EMPTY.copy(friends = listOf(Friend(id(101), "민지", NOW)))))
            viewModel.refresh()

            assertFalse(viewModel.sharePrompt.value)
            assertEquals(NOW, profiles.observe().first().friendSharePromptedAt)
        }

    @Test
    fun `답하지 않고 닫으면 다음 refresh에 다시 묻는다`() =
        runTest {
            val viewModel = home(FakeFriendRepository(FriendsHome.EMPTY.copy(friends = listOf(Friend(id(101), "민지", NOW)))))
            viewModel.refresh()
            viewModel.dismissSharePrompt()
            assertFalse(viewModel.sharePrompt.value)

            viewModel.refresh()
            assertTrue(viewModel.sharePrompt.value)
        }
}
