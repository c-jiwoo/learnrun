package com.learnrun.core.data.friends

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.friends.entity.FriendBlockEntity
import com.learnrun.core.data.friends.entity.FriendCodeEntity
import com.learnrun.core.data.friends.entity.FriendEntity
import com.learnrun.core.data.friends.entity.FriendRequestEntity
import com.learnrun.core.data.friends.entity.FriendSyncStateEntity
import com.learnrun.core.domain.friends.FriendRequestDirection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** 014 T011: 친구 캐시는 응답 하나로 통째로 바뀌고, 목록 순서는 openapi FriendsHome 규칙을 따른다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendDaoTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: LearnRunDatabase
    private lateinit var dao: FriendDao

    @Before
    fun setUp() {
        db =
            Room
                .inMemoryDatabaseBuilder(context, LearnRunDatabase::class.java)
                .allowMainThreadQueries()
                .build()
        dao = db.friendDao()
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `응답으로 통째로 바꾸면 이전 친구·요청은 남지 않는다`() =
        runTest {
            dao.replaceHome(code("ABCD2345"), listOf(friend("old", "옛친구")), listOf(request("r-old", INCOMING, 1)), sync(1))

            dao.replaceHome(code("WXYZ6789"), listOf(friend("new", "새친구")), emptyList(), sync(2))

            assertEquals("WXYZ6789", dao.observeCode().first()?.code)
            assertEquals(listOf("new"), dao.observeFriends().first().map { it.peerId })
            assertEquals(emptyList<FriendRequestEntity>(), dao.observeRequests().first())
            assertEquals(Instant.ofEpochMilli(2), dao.observeSyncState().first()?.lastSyncedAt)
        }

    @Test
    fun `친구는 닉네임 순, 받은 요청은 오래된 순, 보낸 요청은 최신 순이다`() =
        runTest {
            dao.replaceHome(
                code("ABCD2345"),
                listOf(friend("b", "나비"), friend("a", "가람"), friend("c", "다솜")),
                listOf(
                    request("in-new", INCOMING, 30),
                    request("out-old", OUTGOING, 10),
                    request("in-old", INCOMING, 20),
                    request("out-new", OUTGOING, 40),
                ),
                sync(1),
            )

            assertEquals(listOf("가람", "나비", "다솜"), dao.observeFriends().first().map { it.nickname })
            assertEquals(listOf("in-old", "in-new", "out-new", "out-old"), dao.observeRequests().first().map { it.requestId })
        }

    @Test
    fun `요청·친구·차단 하나만 지우거나 코드만 바꿀 수 있다`() =
        runTest {
            dao.replaceHome(code("ABCD2345"), listOf(friend("f", "친구")), listOf(request("r", INCOMING, 1)), sync(1))
            dao.replaceBlocks(listOf(FriendBlockEntity("x", "차단", Instant.ofEpochMilli(5))))

            dao.deleteRequest("r")
            dao.deleteFriend("f")
            dao.deleteBlock("x")
            dao.replaceCode(code("WXYZ6789"))

            assertEquals(emptyList<FriendRequestEntity>(), dao.observeRequests().first())
            assertEquals(emptyList<FriendEntity>(), dao.observeFriends().first())
            assertEquals(emptyList<FriendBlockEntity>(), dao.observeBlocks().first())
            assertEquals("WXYZ6789", dao.observeCode().first()?.code)
        }

    @Test
    fun `받기 전에는 코드와 동기화 상태가 없다`() =
        runTest {
            assertNull(dao.observeCode().first())
            assertNull(dao.observeSyncState().first())
        }

    private companion object {
        val INCOMING = FriendRequestDirection.INCOMING
        val OUTGOING = FriendRequestDirection.OUTGOING

        fun code(value: String) =
            FriendCodeEntity(
                code = value,
                shareUrl = "https://k15e104.p.ssafy.io/f/$value",
                issuedAt = Instant.EPOCH,
                fetchedAt = Instant.EPOCH,
            )

        fun friend(
            peerId: String,
            nickname: String,
        ) = FriendEntity(peerId, nickname, Instant.EPOCH)

        fun request(
            id: String,
            direction: FriendRequestDirection,
            requestedAtMillis: Long,
        ) = FriendRequestEntity(
            id,
            direction,
            "peer-$id",
            "상대",
            Instant.ofEpochMilli(requestedAtMillis),
            Instant.ofEpochMilli(requestedAtMillis + 1000),
        )

        fun sync(millis: Long) = FriendSyncStateEntity(lastSyncedAt = Instant.ofEpochMilli(millis), friendLimit = 50)
    }
}
