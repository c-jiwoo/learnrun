package com.learnrun.feature.friends

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.friends.BlockedPeer
import com.learnrun.core.domain.friends.Friend
import com.learnrun.core.domain.friends.FriendErrorCodes
import com.learnrun.core.domain.friends.FriendRequestDirection
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.friends.RequestSource
import com.learnrun.core.domain.friends.SendRequestOutcome
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.feature.friends.FakeFriendRepository.Companion.CODE
import com.learnrun.feature.friends.FakeFriendRepository.Companion.NOW
import com.learnrun.feature.friends.FakeFriendRepository.Companion.id
import com.learnrun.feature.friends.FakeFriendRepository.Companion.request
import com.learnrun.feature.friends.add.AddFriendViewModel
import com.learnrun.feature.friends.blocks.BlockedPeersViewModel
import com.learnrun.feature.friends.home.FriendsHomeViewModel
import com.learnrun.feature.friends.navigation.FriendsRoutes
import com.learnrun.feature.friends.settings.FriendSettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * T026: 친구 탭·친구 추가·차단 목록·설정 ViewModel. 결과 code별 문구는 research R8 표이고, 연결이 없으면 "인터넷에 연결하면 할 수 있어요"다.
 * 코드 복사·링크 공유 intent와 화면 동작은 FriendsFlowUiTest가 본다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendsViewModelTest {
    private val repository =
        FakeFriendRepository(
            FriendsHome(
                code = CODE,
                friends = listOf(Friend(id(201), "서준", NOW)),
                incoming = listOf(request("민지", FriendRequestDirection.INCOMING, 1)),
                outgoing = listOf(request("하늘", FriendRequestDirection.OUTGOING, 2)),
                friendLimit = 50,
                lastSyncedAt = NOW,
            ),
        )

    @BeforeEach
    fun main() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @AfterEach
    fun reset() {
        Dispatchers.resetMain()
    }

    @Test
    fun `친구 탭은 캐시의 코드 요청 친구 수와 상한을 그대로 보여 준다`() =
        runTest {
            val viewModel = FriendsHomeViewModel(repository, FriendsTestProfiles.alreadyPrompted(), FriendsTestProfiles.clock)

            viewModel.home.test {
                var home = awaitItem()
                if (home.code == null) home = awaitItem()
                assertEquals("ABCD2345", home.code?.code)
                assertEquals(listOf("민지"), home.incoming.map { it.nickname })
                assertEquals(listOf("하늘"), home.outgoing.map { it.nickname })
                assertEquals(1, home.friends.size)
                assertEquals(50, home.friendLimit)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `수락 거절 차단 삭제를 저장소로 보내고 오프라인이면 연결 안내를 보낸다`() =
        runTest {
            val viewModel = FriendsHomeViewModel(repository, FriendsTestProfiles.alreadyPrompted(), FriendsTestProfiles.clock)
            viewModel.accept(id(1))
            viewModel.reject(id(1))
            viewModel.block(id(101))
            viewModel.remove(id(201))
            assertEquals(listOf("accept:${id(1)}", "reject:${id(1)}", "block:${id(101)}", "remove:${id(201)}"), repository.calls)

            repository.failure = DomainError.Offline
            viewModel.messages.test {
                viewModel.refresh()
                assertEquals(FriendText(R.string.friends_error_offline), awaitItem())
                assertFalse(viewModel.refreshing.value)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `수락할 때 상대 상한이면 상대 상한 문구다`() =
        runTest {
            val viewModel = FriendsHomeViewModel(repository, FriendsTestProfiles.alreadyPrompted(), FriendsTestProfiles.clock)
            repository.failure = DomainError.Conflict(FriendErrorCodes.PEER_FRIEND_LIMIT_REACHED)

            viewModel.messages.test {
                viewModel.accept(id(1))
                assertEquals(FriendText(R.string.friends_error_peer_limit), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `결과 code마다 R8 표의 문구를 쓴다`() {
        val cases =
            mapOf(
                DomainError.Validation(FriendErrorCodes.FRIEND_CODE_NOT_FOUND) to R.string.friends_error_code_not_found,
                DomainError.Validation(FriendErrorCodes.OWN_FRIEND_CODE) to R.string.friends_error_own_code,
                DomainError.Conflict(FriendErrorCodes.ALREADY_FRIENDS) to R.string.friends_error_already_friends,
                DomainError.Conflict(FriendErrorCodes.FRIEND_REQUEST_ALREADY_SENT) to R.string.friends_error_already_sent,
                DomainError.Validation(FriendErrorCodes.PEER_BLOCKED_BY_ME) to R.string.friends_error_blocked_by_me,
                DomainError.Validation(FriendErrorCodes.FRIEND_REQUEST_NOT_ALLOWED) to R.string.friends_error_not_allowed,
                DomainError.Conflict(FriendErrorCodes.FRIEND_LIMIT_REACHED) to R.string.friends_error_limit,
                DomainError.Validation(FriendErrorCodes.VALIDATION_FAILED) to R.string.friends_error_invalid_code,
                DomainError.Offline to R.string.friends_error_offline,
                DomainError.Unavailable(Duration.ofSeconds(30)) to R.string.friends_error_rate_limited,
                DomainError.Unavailable() to R.string.friends_error_generic,
            )
        cases.forEach { (error, expected) -> assertEquals(expected, FriendMessages.of(error, 50).id, error.toString()) }
        assertEquals(listOf<Any>(50), FriendMessages.of(DomainError.Conflict(FriendErrorCodes.FRIEND_LIMIT_REACHED), 50).args)
    }

    @Test
    fun `친구 추가는 입력을 대문자로 보이고 8자 코드일 때만 보낼 수 있으며 결과 문구를 남긴다`() =
        runTest {
            val viewModel = AddFriendViewModel(repository, SavedStateHandle())

            viewModel.onInputChange("bcde")
            assertEquals("BCDE", viewModel.state.value.input)
            assertFalse(viewModel.state.value.canSend)
            // 붙여넣은 하이픈은 지우고 8자에서 자른다(019 data-model "입력 필터").
            viewModel.onInputChange("bcde-3456-78")
            assertEquals("BCDE3456", viewModel.state.value.input)
            assertTrue(viewModel.state.value.canSend)

            viewModel.send()
            assertEquals(listOf("BCDE3456" to RequestSource.MANUAL), repository.sent)
            assertTrue(viewModel.state.value.succeeded)
            assertEquals(FriendText(R.string.friends_add_requested, listOf("민지")), viewModel.state.value.result)

            repository.failure = DomainError.Offline
            viewModel.send()
            assertFalse(viewModel.state.value.succeeded)
            assertEquals(FriendText(R.string.friends_error_offline), viewModel.state.value.result)
        }

    @Test
    fun `링크로 들어오면 코드가 채워져 있고 LINK로 보내며 맞요청이면 친구가 됐다는 문구다`() =
        runTest {
            repository.sendOutcome = SendRequestOutcome.BecameFriends(Friend(id(301), "민지", NOW))
            val viewModel = AddFriendViewModel(repository, SavedStateHandle(mapOf(FriendsRoutes.CODE_ARG to "bcde3456")))

            assertEquals("BCDE3456", viewModel.state.value.input)
            viewModel.send()

            assertEquals(listOf("BCDE3456" to RequestSource.LINK), repository.sent)
            assertEquals(FriendText(R.string.friends_add_became_friends, listOf("민지")), viewModel.state.value.result)
        }

    @Test
    fun `차단 목록은 들어올 때 다시 받고 해제를 보낸다`() =
        runTest {
            repository.blocks.value = listOf(BlockedPeer(id(401), "도윤", NOW))
            val viewModel = BlockedPeersViewModel(repository)

            viewModel.refresh()
            viewModel.unblock(id(401))

            assertEquals(listOf("refreshBlocks", "unblock:${id(401)}"), repository.calls)
            assertEquals(listOf("도윤"), viewModel.blocks.first { it.isNotEmpty() }.map { it.nickname })
        }

    @Test
    fun `코드를 다시 만들면 완료 문구를 보낸다`() =
        runTest {
            val viewModel =
                FriendSettingsViewModel(
                    repository,
                    FriendsTestProfiles.profiles(),
                    FakePermissionStateProvider(FriendsTestProfiles.clock),
                ) { true }

            viewModel.messages.test {
                viewModel.reissueCode()
                assertEquals(FriendText(R.string.friends_reissued), awaitItem())
                cancelAndIgnoreRemainingEvents()
            }
        }
}
