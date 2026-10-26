package com.learnrun.core.data.friends

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.Instant
import java.util.UUID

// T012: 014 openapi 앱 endpoint의 경로·메서드와 wire 형식.
class FriendsApiTest {
    private val server = MockWebServer()
    private lateinit var api: FriendsApi
    private val peerId = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000002")
    private val requestId = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-000000000001")

    @Before
    fun setUp() {
        server.start()
        api = FriendsApi.create(server.url("/api/v1/").toString(), OkHttpClient())
    }

    @After
    fun tearDown() = server.close()

    @Test
    fun `친구 화면은 GET me_friends로 받고 코드·친구·요청·상한을 읽는다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .body(
                        """
                        {"code":{"code":"ABCD2345","shareUrl":"https://k15e104.p.ssafy.io/f/ABCD2345","issuedAt":"2026-10-26T00:00:00Z"},
                         "friends":[{"peerId":"$peerId","nickname":"민지","since":"2026-10-25T00:00:00Z"}],
                         "incoming":[{"requestId":"$requestId","peerId":"$peerId","nickname":"민지",
                           "requestedAt":"2026-10-24T00:00:00Z","expiresAt":"2026-11-23T00:00:00Z"}],
                         "outgoing":[],"friendLimit":50,"serverTime":"2026-10-26T01:00:00+09:00"}
                        """.trimIndent(),
                    ).build(),
            )

            val home = api.getFriendsHome().body()!!

            val request = server.takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/api/v1/me/friends", request.url.encodedPath)
            assertEquals("ABCD2345", home.code.code)
            assertEquals("민지", home.friends.single().nickname)
            assertEquals(requestId, home.incoming.single().requestId)
            assertEquals(50, home.friendLimit)
            assertEquals(Instant.parse("2026-10-25T16:00:00Z"), home.serverTime)
        }

    @Test
    fun `요청 보내기는 코드와 출처를 POST하고 맞요청이면 friend만 온다`() =
        runTest {
            server.enqueue(
                MockResponse
                    .Builder()
                    .code(201)
                    .body("""{"result":"BECAME_FRIENDS","friend":{"peerId":"$peerId","nickname":"민지","since":"2026-10-26T00:00:00Z"}}""")
                    .build(),
            )

            val result = api.sendFriendRequest(FriendRequestCreateDto(code = "ABCD2345", source = "LINK")).body()!!

            val request = server.takeRequest()
            val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
            assertEquals("POST", request.method)
            assertEquals("/api/v1/me/friend-requests", request.url.encodedPath)
            assertEquals("ABCD2345", body["code"]!!.jsonPrimitive.content)
            assertEquals("LINK", body["source"]!!.jsonPrimitive.content)
            assertEquals("BECAME_FRIENDS", result.result)
            assertNull(result.request)
            assertEquals(peerId, result.friend!!.peerId)
        }

    @Test
    fun `수락·거절·재발급은 콜론 action 경로로 POST한다`() =
        runTest {
            server.enqueue(MockResponse.Builder().body("""{"peerId":"$peerId","nickname":"민지","since":"2026-10-26T00:00:00Z"}""").build())
            server.enqueue(MockResponse.Builder().code(204).build())
            server.enqueue(
                MockResponse
                    .Builder()
                    .body("""{"code":"WXYZ6789","shareUrl":"https://k15e104.p.ssafy.io/f/WXYZ6789","issuedAt":"2026-10-26T00:00:00Z"}""")
                    .build(),
            )

            api.acceptFriendRequest(requestId)
            val rejected = api.rejectFriendRequest(requestId)
            val code = api.reissueFriendCode().body()!!

            assertEquals("/api/v1/me/friend-requests/$requestId:accept", server.takeRequest().url.encodedPath)
            assertEquals("/api/v1/me/friend-requests/$requestId:reject", server.takeRequest().url.encodedPath)
            assertEquals("/api/v1/me/friend-code:reissue", server.takeRequest().url.encodedPath)
            assertEquals(204, rejected.code())
            assertEquals("WXYZ6789", code.code)
        }

    @Test
    fun `삭제·차단·해제·차단 목록 경로와 메서드`() =
        runTest {
            server.enqueue(MockResponse.Builder().code(204).build())
            server.enqueue(MockResponse.Builder().code(204).build())
            server.enqueue(MockResponse.Builder().code(204).build())
            server.enqueue(
                MockResponse
                    .Builder()
                    .body("""{"blocks":[{"peerId":"$peerId","nickname":"민지","blockedAt":"2026-10-26T00:00:00Z"}]}""")
                    .build(),
            )

            api.removeFriend(peerId)
            api.blockPeer(BlockCreateDto(peerId))
            api.unblockPeer(peerId)
            val blocks = api.listBlocks().body()!!

            val remove = server.takeRequest()
            val block = server.takeRequest()
            val unblock = server.takeRequest()
            val list = server.takeRequest()
            assertEquals("DELETE" to "/api/v1/me/friends/$peerId", remove.method to remove.url.encodedPath)
            assertEquals("POST" to "/api/v1/me/blocks", block.method to block.url.encodedPath)
            assertEquals(
                peerId.toString(),
                Json
                    .parseToJsonElement(block.body!!.utf8())
                    .jsonObject["peerId"]!!
                    .jsonPrimitive.content,
            )
            assertEquals("DELETE" to "/api/v1/me/blocks/$peerId", unblock.method to unblock.url.encodedPath)
            assertEquals("GET" to "/api/v1/me/blocks", list.method to list.url.encodedPath)
            assertEquals("민지", blocks.blocks.single().nickname)
        }
}
