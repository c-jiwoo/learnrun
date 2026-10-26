package com.learnrun.core.data.friends

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.domain.friends.FriendErrorCodes
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

// T013: fake flavor의 친구 API가 서버 계약(research R7·R8)과 같은 규칙·오류 code로 답한다.
class FakeFriendsApiTest {
    private val clock = FixedClock(Instant.parse("2026-10-26T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val api = FakeFriendsApi(clock)
    private val a = FakeFriendsApi.A
    private val b = FakeFriendsApi.B
    private val c = FakeFriendsApi.C

    @Test
    fun `B가 A 코드로 요청하고 A가 수락하면 양쪽 친구 목록에 보인다`() =
        runTest {
            api.currentAccount = b
            assertEquals("REQUESTED", api.sendFriendRequest(FriendRequestCreateDto(" abcd-2345 ")).body()!!.result)
            assertEquals(
                listOf(a.id),
                api
                    .getFriendsHome()
                    .body()!!
                    .outgoing
                    .map { it.peerId },
            )

            api.currentAccount = a
            val incoming =
                api
                    .getFriendsHome()
                    .body()!!
                    .incoming
                    .single()
            api.acceptFriendRequest(incoming.requestId)

            assertEquals(
                listOf("민지"),
                api
                    .getFriendsHome()
                    .body()!!
                    .friends
                    .map { it.nickname },
            )
            api.currentAccount = b
            val home = api.getFriendsHome().body()!!
            assertEquals(listOf("나"), home.friends.map { it.nickname })
            assertEquals(emptyList<FriendRequestItemDto>(), home.outgoing)
        }

    @Test
    fun `거절된 요청은 보낸 사람에게 만료 전까지 남고 다시 보내면 이미 보냈다고 한다`() =
        runTest {
            api.currentAccount = c
            api.sendFriendRequest(FriendRequestCreateDto(a.code))
            api.currentAccount = a
            api.rejectFriendRequest(
                api
                    .getFriendsHome()
                    .body()!!
                    .incoming
                    .single()
                    .requestId,
            )
            assertEquals(emptyList<FriendRequestItemDto>(), api.getFriendsHome().body()!!.incoming)

            api.currentAccount = c
            assertEquals(
                1,
                api
                    .getFriendsHome()
                    .body()!!
                    .outgoing.size,
            )
            assertError(409, FriendErrorCodes.FRIEND_REQUEST_ALREADY_SENT, api.sendFriendRequest(FriendRequestCreateDto(a.code)))

            clock.advance(Duration.ofDays(30).plusMinutes(1))
            assertEquals(emptyList<FriendRequestItemDto>(), api.getFriendsHome().body()!!.outgoing)
            assertEquals(201, api.sendFriendRequest(FriendRequestCreateDto(a.code)).code())
        }

    @Test
    fun `맞요청은 바로 친구가 된다`() =
        runTest {
            api.currentAccount = b
            api.sendFriendRequest(FriendRequestCreateDto(a.code))
            api.currentAccount = a

            val result = api.sendFriendRequest(FriendRequestCreateDto(b.code)).body()!!

            assertEquals("BECAME_FRIENDS", result.result)
            assertEquals(b.id, result.friend!!.peerId)
        }

    @Test
    fun `자기 코드·이미 친구·없는 코드·형식 오류를 서버 code로 거절한다`() =
        runTest {
            assertError(422, FriendErrorCodes.OWN_FRIEND_CODE, api.sendFriendRequest(FriendRequestCreateDto(a.code)))
            assertError(404, FriendErrorCodes.FRIEND_CODE_NOT_FOUND, api.sendFriendRequest(FriendRequestCreateDto("ZZZZ2222")))
            assertError(400, FriendErrorCodes.VALIDATION_FAILED, api.sendFriendRequest(FriendRequestCreateDto("ABC")))

            befriend(a, b)
            api.currentAccount = a
            assertError(409, FriendErrorCodes.ALREADY_FRIENDS, api.sendFriendRequest(FriendRequestCreateDto(b.code)))
        }

    @Test
    fun `받은 요청에서 차단하면 상대는 만료 전까지 요청 보냄, 만료 뒤에는 요청할 수 없다`() =
        runTest {
            api.currentAccount = c
            api.sendFriendRequest(FriendRequestCreateDto(a.code))
            api.currentAccount = a
            assertEquals(204, api.blockPeer(BlockCreateDto(c.id)).code())
            assertEquals(
                listOf(c.id),
                api
                    .listBlocks()
                    .body()!!
                    .blocks
                    .map { it.peerId },
            )
            assertError(422, FriendErrorCodes.PEER_BLOCKED_BY_ME, api.sendFriendRequest(FriendRequestCreateDto(c.code)))

            api.currentAccount = c
            assertEquals(
                1,
                api
                    .getFriendsHome()
                    .body()!!
                    .outgoing.size,
            )
            clock.advance(Duration.ofDays(31))
            assertError(403, FriendErrorCodes.FRIEND_REQUEST_NOT_ALLOWED, api.sendFriendRequest(FriendRequestCreateDto(a.code)))

            api.currentAccount = a
            api.unblockPeer(c.id)
            assertEquals(emptyList<BlockedPeerDto>(), api.listBlocks().body()!!.blocks)
            assertEquals(emptyList<FriendDto>(), api.getFriendsHome().body()!!.friends)
        }

    @Test
    fun `친구도 요청자도 아닌 사람은 차단할 수 없다`() =
        runTest {
            assertError(404, FriendErrorCodes.NOT_FOUND, api.blockPeer(BlockCreateDto(b.id)))
        }

    @Test
    fun `상한에 닿으면 요청과 수락을 막고 상대가 꽉 찼으면 따로 알린다`() =
        runTest {
            val limited = FakeFriendsApi(clock, friendLimit = 1)
            // A가 C에게 먼저 요청해 두고 B와 친구가 된다.
            limited.currentAccount = a
            limited.sendFriendRequest(FriendRequestCreateDto(c.code))
            limited.currentAccount = b
            limited.sendFriendRequest(FriendRequestCreateDto(a.code))
            limited.currentAccount = a
            limited.acceptFriendRequest(
                limited
                    .getFriendsHome()
                    .body()!!
                    .incoming
                    .single()
                    .requestId,
            )

            // B도 A와 친구라 꽉 찼다. B→C에는 보낸 요청이 없다.
            limited.currentAccount = b
            assertError(409, FriendErrorCodes.FRIEND_LIMIT_REACHED, limited.sendFriendRequest(FriendRequestCreateDto(c.code)))
            limited.currentAccount = c
            val fromA =
                limited
                    .getFriendsHome()
                    .body()!!
                    .incoming
                    .single()
            assertError(409, FriendErrorCodes.PEER_FRIEND_LIMIT_REACHED, limited.acceptFriendRequest(fromA.requestId))
            assertEquals(
                1,
                limited
                    .getFriendsHome()
                    .body()!!
                    .incoming.size,
            )
        }

    @Test
    fun `코드를 재발급하면 이전 코드는 다시 쓸 수 없다`() =
        runTest {
            val old =
                api
                    .getFriendsHome()
                    .body()!!
                    .code.code
            val new = api.reissueFriendCode().body()!!

            assertNotEquals(old, new.code)
            assertTrue(new.shareUrl.endsWith(new.code))
            api.currentAccount = b
            assertError(404, FriendErrorCodes.FRIEND_CODE_NOT_FOUND, api.sendFriendRequest(FriendRequestCreateDto(old)))
            assertEquals(201, api.sendFriendRequest(FriendRequestCreateDto(new.code)).code())
        }

    private suspend fun befriend(
        requester: FakeFriendAccount,
        addressee: FakeFriendAccount,
    ) {
        api.currentAccount = requester
        api.sendFriendRequest(FriendRequestCreateDto(addressee.code))
        befriendAt(requester, addressee)
    }

    private suspend fun befriendAt(
        requester: FakeFriendAccount,
        addressee: FakeFriendAccount,
    ) {
        api.currentAccount = addressee
        api
            .getFriendsHome()
            .body()!!
            .incoming
            .firstOrNull { it.peerId == requester.id }
            ?.let { api.acceptFriendRequest(it.requestId) }
    }

    private fun assertError(
        status: Int,
        code: String,
        response: Response<*>,
    ) {
        assertEquals(status, response.code())
        val error = NetworkJson.json.decodeFromString(ErrorDto.serializer(), response.errorBody()!!.string())
        assertEquals(code, error.error.code)
    }
}
