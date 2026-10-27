package com.learnrun.feature.friends

import com.learnrun.core.domain.common.DomainError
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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.util.UUID

/** 화면·ViewModel 테스트용 저장소. 결과를 미리 정해 두고 부른 기록을 남긴다. */
internal class FakeFriendRepository(
    initial: FriendsHome = FriendsHome.EMPTY,
) : FriendRepository {
    val home = MutableStateFlow(initial)
    val blocks = MutableStateFlow<List<BlockedPeer>>(emptyList())
    val calls = mutableListOf<String>()
    val sent = mutableListOf<Pair<String, RequestSource>>()

    /** null이면 성공한다. */
    var failure: DomainError? = null
    var sendOutcome: SendRequestOutcome = SendRequestOutcome.Requested(request("민지", FriendRequestDirection.OUTGOING))

    override fun observeHome(): Flow<FriendsHome> = home

    override suspend fun refresh(): DomainResult<Unit> = result("refresh", Unit)

    override suspend fun sendRequest(
        code: String,
        source: RequestSource,
    ): DomainResult<SendRequestOutcome> {
        sent += code to source
        return result("send", sendOutcome)
    }

    override suspend fun accept(requestId: Id): DomainResult<Friend> = result("accept:$requestId", Friend(requestId, "민지", NOW))

    override suspend fun reject(requestId: Id): DomainResult<Unit> = result("reject:$requestId", Unit)

    override suspend fun remove(peerId: Id): DomainResult<Unit> = result("remove:$peerId", Unit)

    override suspend fun block(peerId: Id): DomainResult<Unit> = result("block:$peerId", Unit)

    override fun observeBlocks(): Flow<List<BlockedPeer>> = blocks

    override suspend fun refreshBlocks(): DomainResult<Unit> = result("refreshBlocks", Unit)

    override suspend fun unblock(peerId: Id): DomainResult<Unit> = result("unblock:$peerId", Unit)

    override suspend fun reissueCode(): DomainResult<FriendCode> = result("reissue", CODE)

    private fun <T> result(
        call: String,
        value: T,
    ): DomainResult<T> {
        calls += call
        return failure?.let { DomainResult.Failure(it) } ?: DomainResult.Success(value)
    }

    companion object {
        val NOW: Instant = Instant.parse("2026-10-27T00:00:00Z")
        val CODE = FriendCode("ABCD2345", "https://k15e104.p.ssafy.io/f/ABCD2345", NOW)

        fun id(n: Int): Id = Id(UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-%012d".format(n)))

        fun request(
            nickname: String,
            direction: FriendRequestDirection,
            n: Int = 1,
        ) = FriendRequestItem(id(n), direction, id(100 + n), nickname, NOW, NOW.plusSeconds(30L * 24 * 3600))
    }
}
