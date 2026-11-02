package com.learnrun.feature.friends

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.BlockedPeer
import com.learnrun.core.domain.friends.Friend
import com.learnrun.core.domain.friends.FriendCode
import com.learnrun.core.domain.friends.FriendRepository
import com.learnrun.core.domain.friends.FriendRequestDirection
import com.learnrun.core.domain.friends.FriendRequestItem
import com.learnrun.core.domain.friends.FriendsHome
import com.learnrun.core.domain.friends.RequestSource
import com.learnrun.core.domain.friends.SendRequestOutcome
import com.learnrun.core.domain.model.Id
import com.learnrun.feature.friends.add.AddFriendRoute
import com.learnrun.feature.friends.add.AddFriendTestTags
import com.learnrun.feature.friends.add.AddFriendViewModel
import com.learnrun.feature.friends.blocks.BlockedPeersRoute
import com.learnrun.feature.friends.blocks.BlockedPeersViewModel
import com.learnrun.feature.friends.home.FriendsHomeRoute
import com.learnrun.feature.friends.home.FriendsHomeTestTags
import com.learnrun.feature.friends.home.FriendsHomeViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

/**
 * T042: 친구 화면 흐름. 요청 보냄 → 받은 요청 수락 → 친구 목록 → 삭제 → 차단 → 차단 목록 해제를 화면에서 따라간다. 두 계정 대신 요청·수락·차단을 서버 규칙대로
 * 바꾸는 메모리 저장소를 쓴다(서버 규칙 자체는 서버 테스트와 FakeFriendsApiTest가 본다).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class FriendsFlowUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val world = InMemoryFriends()

    @Test
    fun `코드로 요청을 보내면 결과 문구가 보이고 친구 탭의 보낸 요청에 남는다`() {
        val add = AddFriendViewModel(world, SavedStateHandle())
        compose.setContent { LearnRunTheme(darkTheme = false) { AddFriendRoute(viewModel = add, onBack = {}) } }

        compose.onNodeWithTag(AddFriendTestTags.SEND).assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("bcde3456")
        compose.onNodeWithTag(AddFriendTestTags.SEND).assertIsEnabled().performClick()

        compose.onNodeWithTag(AddFriendTestTags.RESULT).assertTextEquals("민지님에게 친구 요청을 보냈어요")
        assertEquals(
            listOf("민지"),
            world.home.value.outgoing
                .map { it.nickname },
        )
    }

    @Test
    fun `받은 요청을 수락하고 삭제한 뒤 다시 친구가 된 사람을 차단하고 차단 목록에서 푼다`() {
        world.receive("서준")
        val home = FriendsHomeViewModel(world, FriendsTestProfiles.alreadyPrompted(), FriendsTestProfiles.clock)
        val blocks = BlockedPeersViewModel(world)
        var showBlocks by mutableStateOf(false)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                if (showBlocks) {
                    BlockedPeersRoute(viewModel = blocks, onBack = {})
                } else {
                    FriendsHomeRoute(viewModel = home, onAddFriend = {})
                }
            }
        }

        compose.onNodeWithTag(FriendsHomeTestTags.CODE).assertTextEquals("ABCD2345")
        compose.onNodeWithText("요청").assertExists()
        compose.onNodeWithText("새 요청 1개").assertExists()
        compose.onNodeWithText("수락").performScrollTo().performClick()
        compose.onNodeWithTag(FriendsHomeTestTags.COUNT).assertTextEquals("1/50명")
        compose.onNodeWithText("서준").assertExists()

        // 친구별 동작은 더보기 시트에서 고르고 확인 dialog를 한 번 더 거친다.
        compose.onNodeWithContentDescription("서준님 더보기").performScrollTo().performClick()
        compose.onNodeWithText("친구 삭제").performClick()
        compose.onNodeWithText("친구를 삭제할까요?").assertExists()
        compose.onNodeWithText("삭제").performClick()
        compose.onNodeWithText("아직 친구가 없어요").assertExists()

        world.receive("서준")
        compose.onNodeWithText("수락").performScrollTo().performClick()
        compose.onNodeWithContentDescription("서준님 더보기").performScrollTo().performClick()
        compose.onNodeWithText("차단").performClick()
        compose.onNodeWithText("차단할까요?").assertExists()
        compose.onNodeWithText("차단").performClick()
        compose.onNodeWithTag(FriendsHomeTestTags.COUNT).assertTextEquals("0/50명")
        assertEquals(listOf("서준"), world.blocks.value.map { it.nickname })

        showBlocks = true
        compose.onNodeWithText("서준").assertExists()
        compose.onNodeWithText("차단 해제").performClick()
        compose.onNodeWithText("차단을 풀까요?").assertExists()
        compose.onAllNodesWithText("차단 해제")[1].performClick()
        compose.onNodeWithText("차단한 사람이 없어요").assertExists()
        assertEquals(emptyList<Friend>(), world.home.value.friends)
    }

    /** 요청·수락·삭제·차단을 서버 규칙대로 바꾸는 메모리 저장소. 상대 쪽은 [receive]로 흉내 낸다. */
    private class InMemoryFriends : FriendRepository {
        private val now = Instant.parse("2026-10-27T00:00:00Z")
        val home =
            MutableStateFlow(
                FriendsHome(
                    FriendCode("ABCD2345", "https://learn-run.run/f/ABCD2345", now),
                    emptyList(),
                    emptyList(),
                    emptyList(),
                    50,
                    now,
                ),
            )
        val blocks = MutableStateFlow<List<BlockedPeer>>(emptyList())
        private val peers = mutableMapOf<String, Id>()
        private var next = 0

        fun receive(nickname: String) {
            home.update { it.copy(incoming = it.incoming + item(nickname, FriendRequestDirection.INCOMING)) }
        }

        override fun observeHome(): Flow<FriendsHome> = home

        override suspend fun refresh(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun sendRequest(
            code: String,
            source: RequestSource,
        ): DomainResult<SendRequestOutcome> {
            val request = item("민지", FriendRequestDirection.OUTGOING)
            home.update { it.copy(outgoing = it.outgoing + request) }
            return DomainResult.Success(SendRequestOutcome.Requested(request))
        }

        override suspend fun accept(requestId: Id): DomainResult<Friend> {
            val request = home.value.incoming.first { it.requestId == requestId }
            val friend = Friend(request.peerId, request.nickname, now)
            home.update { it.copy(incoming = it.incoming - request, friends = it.friends + friend) }
            return DomainResult.Success(friend)
        }

        override suspend fun reject(requestId: Id): DomainResult<Unit> {
            home.update { it.copy(incoming = it.incoming.filterNot { request -> request.requestId == requestId }) }
            return DomainResult.Success(Unit)
        }

        override suspend fun remove(peerId: Id): DomainResult<Unit> {
            home.update { it.copy(friends = it.friends.filterNot { friend -> friend.peerId == peerId }) }
            return DomainResult.Success(Unit)
        }

        override suspend fun block(peerId: Id): DomainResult<Unit> {
            val nickname = peers.entries.first { it.value == peerId }.key
            home.update {
                it.copy(
                    friends = it.friends.filterNot { friend -> friend.peerId == peerId },
                    incoming = it.incoming.filterNot { request -> request.peerId == peerId },
                )
            }
            blocks.update { it + BlockedPeer(peerId, nickname, now) }
            return DomainResult.Success(Unit)
        }

        override fun observeBlocks(): Flow<List<BlockedPeer>> = blocks

        override suspend fun refreshBlocks(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun unblock(peerId: Id): DomainResult<Unit> {
            blocks.update { list -> list.filterNot { it.peerId == peerId } }
            return DomainResult.Success(Unit)
        }

        override suspend fun reissueCode(): DomainResult<FriendCode> = DomainResult.Success(home.value.code!!)

        private fun item(
            nickname: String,
            direction: FriendRequestDirection,
        ): FriendRequestItem {
            next += 1
            val peer = peers.getOrPut(nickname) { Id(UUID.nameUUIDFromBytes(nickname.toByteArray())) }
            return FriendRequestItem(
                Id(UUID.nameUUIDFromBytes("request-$next".toByteArray())),
                direction,
                peer,
                nickname,
                now,
                now.plusSeconds(86_400),
            )
        }
    }
}
