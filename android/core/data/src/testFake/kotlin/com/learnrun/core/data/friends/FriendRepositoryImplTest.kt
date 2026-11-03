package com.learnrun.core.data.friends

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.friends.FriendErrorCodes
import com.learnrun.core.domain.friends.RequestSource
import com.learnrun.core.domain.friends.SendRequestOutcome
import com.learnrun.core.domain.model.Id
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * T024: 친구 캐시는 `refresh`로 통째로 바뀌고, 오프라인이면 캐시를 그대로 두고 `Offline`이다. 서버 code는 계약 표대로 `DomainError`에 담고, 거절은
 * Room에서 바로 지운다. fake flavor의 FakeFriendsApi를 서버 대신 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendRepositoryImplTest {
    private val clock = FixedClock(Instant.parse("2026-10-27T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val fake = FakeFriendsApi(clock)
    private val api = SwitchableApi(fake)
    private lateinit var account: TestAccount
    private lateinit var repository: FriendRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = FriendRepositoryImpl(account.databases, api, clock)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `한 번도 받지 못했으면 코드가 없고 refresh하면 캐시를 통째로 채운다`() =
        runTest {
            assertNull(repository.observeHome().first().code)

            fake.currentAccount = FakeFriendsApi.B
            fake.sendFriendRequest(FriendRequestCreateDto(FakeFriendsApi.A.code))
            fake.currentAccount = FakeFriendsApi.A
            assertTrue(repository.refresh() is DomainResult.Success)

            val home = repository.observeHome().first()
            assertEquals(FakeFriendsApi.A.code, home.code?.code)
            assertEquals(listOf("민지"), home.incoming.map { it.nickname })
            assertEquals(clock.now(), home.lastSyncedAt)
            assertEquals(50, home.friendLimit)
        }

    @Test
    fun `응답을 기다리는 사이 계정이 바뀌면 친구 목록과 차단 목록을 새 계정 DB에 쓰지 않는다`() =
        runTest {
            val other = Id(java.util.UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000415"))
            // A에게 차단 목록이 있어야 새 계정 DB에 쓰였는지 구분된다.
            fake.blockPeer(BlockCreateDto(FakeFriendsApi.B.id))
            api.beforeResponse = { account.databases.open(other) }

            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.refresh())
            // 지금 열린 B DB에는 A의 친구 코드·목록이 없다.
            assertEquals(other, account.databases.currentUserId())
            val home = repository.observeHome().first()
            assertNull(home.code)
            assertNull(home.lastSyncedAt)

            // 차단 목록도 A 계정으로 요청한 사이 B로 바뀌는 상황을 다시 만든다.
            account.databases.open(account.userId)
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.refreshBlocks())
            assertEquals(other, account.databases.currentUserId())
            assertTrue(
                account.db
                    .friendDao()
                    .observeBlocks()
                    .first()
                    .isEmpty(),
            )
        }

    @Test
    fun `계정 DB가 닫혀 있으면 서버에 묻지 않고 Unauthenticated다`() =
        runTest {
            account.databases.lock()

            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.refresh())
            assertEquals(DomainResult.Failure(DomainError.Unauthenticated), repository.refreshBlocks())
            assertEquals(0, api.calls)
        }

    @Test
    fun `오프라인이면 캐시를 그대로 두고 Offline이다`() =
        runTest {
            repository.refresh()
            val before = repository.observeHome().first()

            api.offline = true
            assertEquals(DomainResult.Failure(DomainError.Offline), repository.refresh())
            assertEquals(DomainResult.Failure(DomainError.Offline), repository.sendRequest(FakeFriendsApi.B.code, RequestSource.MANUAL))

            assertEquals(before, repository.observeHome().first())
        }

    @Test
    fun `서버 code를 계약 표대로 DomainError에 담는다`() =
        runTest {
            assertEquals(
                DomainResult.Failure(DomainError.Validation(FriendErrorCodes.OWN_FRIEND_CODE)),
                repository.sendRequest(FakeFriendsApi.A.code, RequestSource.MANUAL),
            )
            assertEquals(
                DomainResult.Failure(DomainError.Validation(FriendErrorCodes.FRIEND_CODE_NOT_FOUND)),
                repository.sendRequest("ZZZZZZZZ", RequestSource.MANUAL),
            )
            assertEquals(
                DomainResult.Failure(DomainError.Validation(FriendErrorCodes.VALIDATION_FAILED)),
                repository.sendRequest("abc", RequestSource.MANUAL),
            )
            repository.sendRequest(FakeFriendsApi.B.code, RequestSource.MANUAL)
            assertEquals(
                DomainResult.Failure(DomainError.Conflict(FriendErrorCodes.FRIEND_REQUEST_ALREADY_SENT)),
                repository.sendRequest(FakeFriendsApi.B.code, RequestSource.MANUAL),
            )

            // C가 받은 요청에서 나를 차단하고 그 요청이 만료되면 403 FRIEND_REQUEST_NOT_ALLOWED이고, 이것도 Validation이다.
            repository.sendRequest(FakeFriendsApi.C.code, RequestSource.MANUAL)
            fake.currentAccount = FakeFriendsApi.C
            fake.blockPeer(BlockCreateDto(FakeFriendsApi.A.id))
            fake.currentAccount = FakeFriendsApi.A
            clock.advance(Duration.ofDays(31))
            assertEquals(
                DomainResult.Failure(DomainError.Validation(FriendErrorCodes.FRIEND_REQUEST_NOT_ALLOWED)),
                repository.sendRequest(FakeFriendsApi.C.code, RequestSource.LINK),
            )
        }

    @Test
    fun `요청이 성공하면 refresh까지 마쳐 보낸 요청이 캐시에 있다`() =
        runTest {
            val outcome = repository.sendRequest(" bcde-3456 ", RequestSource.MANUAL)

            assertTrue((outcome as DomainResult.Success).value is SendRequestOutcome.Requested)
            assertEquals(
                listOf("민지"),
                repository
                    .observeHome()
                    .first()
                    .outgoing
                    .map { it.nickname },
            )
        }

    @Test
    fun `거절하면 Room에서 바로 지우고 수락하면 친구 목록에 들어온다`() =
        runTest {
            fake.currentAccount = FakeFriendsApi.B
            fake.sendFriendRequest(FriendRequestCreateDto(FakeFriendsApi.A.code))
            fake.currentAccount = FakeFriendsApi.C
            fake.sendFriendRequest(FriendRequestCreateDto(FakeFriendsApi.A.code))
            fake.currentAccount = FakeFriendsApi.A
            repository.refresh()
            val incoming = repository.observeHome().first().incoming
            val fromB = incoming.first { it.nickname == "민지" }
            val fromC = incoming.first { it.nickname == "서준" }

            api.offlineAfterWrite = true
            assertTrue(repository.reject(fromB.requestId) is DomainResult.Success)
            assertEquals(
                listOf("서준"),
                repository
                    .observeHome()
                    .first()
                    .incoming
                    .map { it.nickname },
            )

            api.offlineAfterWrite = false
            assertTrue(repository.accept(fromC.requestId) is DomainResult.Success)
            assertEquals(
                listOf("서준"),
                repository
                    .observeHome()
                    .first()
                    .friends
                    .map { it.nickname },
            )
        }

    @Test
    fun `차단하면 친구와 차단 목록이 갱신되고 해제하면 차단 목록에서 빠진다`() =
        runTest {
            fake.currentAccount = FakeFriendsApi.B
            fake.sendFriendRequest(FriendRequestCreateDto(FakeFriendsApi.A.code))
            fake.currentAccount = FakeFriendsApi.A
            repository.refresh()
            val fromB =
                repository
                    .observeHome()
                    .first()
                    .incoming
                    .single()
            repository.accept(fromB.requestId)
            val peer: Id =
                repository
                    .observeHome()
                    .first()
                    .friends
                    .single()
                    .peerId

            assertTrue(repository.block(peer) is DomainResult.Success)
            assertEquals(emptyList<Any>(), repository.observeHome().first().friends)
            assertEquals(listOf("민지"), repository.observeBlocks().first().map { it.nickname })

            assertTrue(repository.unblock(peer) is DomainResult.Success)
            assertEquals(emptyList<Any>(), repository.observeBlocks().first())
        }

    @Test
    fun `코드를 다시 만들면 캐시의 코드만 바뀐다`() =
        runTest {
            repository.refresh()

            val code = (repository.reissueCode() as DomainResult.Success).value

            assertTrue(code.code != FakeFriendsApi.A.code)
            assertEquals(
                code.code,
                repository
                    .observeHome()
                    .first()
                    .code
                    ?.code,
            )
        }

    /** 연결 실패를 흉내 낸다. [offlineAfterWrite]는 쓰기는 성공하고 뒤따르는 조회만 실패하게 한다. */
    private class SwitchableApi(
        private val delegate: FriendsApi,
    ) : FriendsApi by delegate {
        var offline = false
        var offlineAfterWrite = false
        var calls = 0

        // 응답을 돌려주기 직전에 부른다. 응답을 기다리는 사이 계정이 바뀐 상황을 만든다.
        var beforeResponse: suspend () -> Unit = {}

        override suspend fun getFriendsHome() =
            online { delegate.getFriendsHome() }
                .also { if (offlineAfterWrite) throw IOException() }
                .also { beforeResponse() }

        override suspend fun listBlocks() = online { delegate.listBlocks() }.also { beforeResponse() }

        override suspend fun sendFriendRequest(body: FriendRequestCreateDto) = online { delegate.sendFriendRequest(body) }

        override suspend fun rejectFriendRequest(requestId: java.util.UUID) = online { delegate.rejectFriendRequest(requestId) }

        private inline fun <T> online(block: () -> T): T {
            calls++
            if (offline) throw IOException("offline")
            return block()
        }
    }
}
