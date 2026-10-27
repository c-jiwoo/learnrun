package com.learnrun.core.data.friends

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.friends.FriendPushHandler.Outcome
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T046: 형식·계정·로컬 수신·알림 권한 순서로 거르고, 통과하면 friends 채널에 띄우며 탭하면 친구 탭으로 간다(fcm-messages.md "앱 수신 처리").
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendPushHandlerTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00001401"))
    private val clock = FixedClock(Instant.parse("2026-10-27T09:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val auth = FakeAuth(Session(owner, HINT))
    private val profiles = InMemoryProfileRepository(owner, clock, SeededIdGenerator(1401))
    private val permissions = FakePermissionStateProvider(clock)
    private val publisher = FriendNotificationPublisher(context)
    private var refreshes = 0
    private val handler = FriendPushHandler(auth, profiles, permissions, publisher) { refreshes++ }
    private val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))

    @Before
    fun setUp() {
        permissions.updateOs { it.copy(notification = GrantState.GRANTED) }
    }

    @Test
    fun `모르는 schema·type·phraseKey와 분 없는 달리기 알림은 버린다`() =
        runBlocking {
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(run() + ("schema" to "2")))
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(run() + ("type" to "FRIEND_UNKNOWN")))
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(run() + ("phraseKey" to "friend.request_received")))
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(run() - "minutes"))
            assertEquals(0, notifications.allNotifications.size)
        }

    @Test
    fun `accountHint가 다르거나 로그아웃 상태면 버리고 요청이어도 갱신하지 않는다`() =
        runBlocking {
            assertEquals(Outcome.DROPPED_ACCOUNT, handler.handle(request() + ("accountHint" to "0000000000000000")))
            auth.session.value = null
            assertEquals(Outcome.DROPPED_ACCOUNT, handler.handle(request()))

            assertEquals(0, refreshes)
            assertEquals(0, notifications.allNotifications.size)
        }

    @Test
    fun `이 기기에서 받기를 끄면 달리기 알림만 버린다`() =
        runBlocking {
            profiles.patch(ProfilePatch(friendNotificationReceive = Patch.Set(false)))

            assertEquals(Outcome.DROPPED_RECEIVE_OFF, handler.handle(run()))
            assertEquals(Outcome.SHOWN, handler.handle(request()))
        }

    @Test
    fun `알림 권한이 없거나 friends 채널이 꺼져 있으면 버리지만 요청은 갱신한다`() =
        runBlocking {
            permissions.updateOs { it.copy(notification = GrantState.DENIED) }
            assertEquals(Outcome.DROPPED_PERMISSION, handler.handle(request()))
            assertEquals(1, refreshes)

            permissions.updateOs { it.copy(notification = GrantState.GRANTED) }
            context
                .getSystemService(NotificationManager::class.java)
                .createNotificationChannel(
                    NotificationChannel(FriendNotificationPublisher.CHANNEL_ID, "친구 소식", NotificationManager.IMPORTANCE_NONE),
                )
            assertEquals(Outcome.DROPPED_PERMISSION, handler.handle(run()))
            assertEquals(0, notifications.allNotifications.size)
        }

    @Test
    fun `통과하면 friends 채널에 문구를 채워 띄우고 탭하면 친구 탭으로 간다`() =
        runBlocking {
            assertEquals(Outcome.SHOWN, handler.handle(run()))

            val shown = notifications.allNotifications.single()
            assertEquals(FriendNotificationPublisher.CHANNEL_ID, shown.channelId)
            assertEquals("민지님이 오늘 32분 달리기를 끝냈어요", shown.extras.getCharSequence("android.text").toString())
            val tap = shadowOf(shown.contentIntent).savedIntent
            assertEquals(FriendNotificationPublisher.DESTINATION_FRIENDS, tap.getStringExtra(FriendNotificationPublisher.EXTRA_DESTINATION))
            assertNull(tap.data)
            assertEquals(
                "친구 소식",
                context
                    .getSystemService(
                        NotificationManager::class.java,
                    ).getNotificationChannel(FriendNotificationPublisher.CHANNEL_ID)
                    .name,
            )
            assertEquals(0, refreshes)
        }

    @Test
    fun `같은 친구의 알림은 덮어쓰고 다른 친구는 따로 남는다`() =
        runBlocking {
            handler.handle(run())
            handler.handle(run() + ("minutes" to "40") + ("phraseKey" to "friend.run_finished"))
            handler.handle(run() + ("nickname" to "서준"))

            assertEquals(2, notifications.allNotifications.size)
            assertEquals(
                setOf("민지님이 40분 달리기를 끝냈어요", "서준님이 오늘 32분 달리기를 끝냈어요"),
                notifications.allNotifications.map { it.extras.getCharSequence("android.text").toString() }.toSet(),
            )
        }

    private fun run(): Map<String, String> =
        mapOf(
            "schema" to "1",
            "type" to "FRIEND_RUN_FINISHED",
            "sentAt" to "2026-10-27T09:00:00Z",
            "accountHint" to HINT,
            "phraseKey" to "friend.run_finished.today",
            "nickname" to "민지",
            "minutes" to "32",
        )

    private fun request(): Map<String, String> =
        mapOf(
            "schema" to "1",
            "type" to "FRIEND_REQUEST_RECEIVED",
            "sentAt" to "2026-10-27T09:00:00Z",
            "accountHint" to HINT,
            "phraseKey" to "friend.request_received",
            "nickname" to "서준",
        )

    private class FakeAuth(
        initial: Session?,
    ) : AuthRepository {
        val session = MutableStateFlow(initial)

        override fun observeSession(): Flow<Session?> = session

        override suspend fun signIn(
            credential: GoogleCredential,
            signup: SignupInput?,
        ): DomainResult<Session> = error("not used")

        override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> = error("not used")

        override suspend fun requestDeletion(): DomainResult<DeletionChallenge> = error("not used")

        override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> = error("not used")
    }

    private companion object {
        const val HINT = "9c1e0b7a42d3f6e8"
    }
}
