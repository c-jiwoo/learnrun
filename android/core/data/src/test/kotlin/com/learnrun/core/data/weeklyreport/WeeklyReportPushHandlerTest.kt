package com.learnrun.core.data.weeklyreport

import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.weeklyreport.WeeklyReportPushHandler.Outcome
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

// T068: schema·phraseKey → accountHint → 로컬 토글 → 알림 권한 순서로 거르고, 통과하면 weekly_report 채널에 띄우며 탭하면 그 주 상세로 간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklyReportPushHandlerTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00001868"))
    private val clock = FixedClock(Instant.parse("2026-11-02T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val auth = FakeAuth(Session(owner, HINT))
    private val profiles = InMemoryProfileRepository(owner, clock, SeededIdGenerator(1868))
    private val permissions = FakePermissionStateProvider(clock)
    private val publisher = WeeklyReportNotificationPublisher(context)
    private var refreshes = 0
    private val handler = WeeklyReportPushHandler(auth, profiles, permissions, publisher) { refreshes++ }
    private val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))

    @Before
    fun setUp() {
        permissions.updateOs { it.copy(notification = GrantState.GRANTED) }
    }

    @Test
    fun `schema·type·phraseKey·weekStart가 다르면 버린다`() =
        runBlocking {
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(ready() + ("schema" to "2")))
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(ready() + ("phraseKey" to "weekly_report.other")))
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(ready() + ("type" to "FRIEND_RUN_FINISHED")))
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(ready() + ("weekStart" to "2026-10-27")))
            assertEquals(Outcome.DROPPED_FORMAT, handler.handle(ready() - "weekStart"))
            assertEquals(0, refreshes)
            assertEquals(0, notifications.allNotifications.size)
        }

    @Test
    fun `accountHint가 다르거나 로그아웃 상태면 버리고 갱신하지 않는다`() =
        runBlocking {
            assertEquals(Outcome.DROPPED_ACCOUNT, handler.handle(ready() + ("accountHint" to "0000000000000000")))
            auth.session.value = null
            assertEquals(Outcome.DROPPED_ACCOUNT, handler.handle(ready()))

            assertEquals(0, refreshes)
            assertEquals(0, notifications.allNotifications.size)
        }

    @Test
    fun `이 기기 프로필에서 주간 리포트 알림을 끄면 띄우지 않지만 목록은 갱신한다`() =
        runBlocking {
            profiles.patch(ProfilePatch(weeklyReportNotificationReceive = Patch.Set(false)))

            assertEquals(Outcome.DROPPED_RECEIVE_OFF, handler.handle(ready()))
            assertEquals(1, refreshes)
            assertEquals(0, notifications.allNotifications.size)
        }

    @Test
    fun `친구 알림 받기를 꺼도 주간 리포트 알림은 띄운다`() =
        runBlocking {
            profiles.patch(ProfilePatch(friendNotificationReceive = Patch.Set(false)))

            assertEquals(Outcome.SHOWN, handler.handle(ready()))
        }

    @Test
    fun `알림 권한이 없으면 버린다`() =
        runBlocking {
            permissions.updateOs { it.copy(notification = GrantState.DENIED) }

            assertEquals(Outcome.DROPPED_PERMISSION, handler.handle(ready()))
            assertEquals(0, notifications.allNotifications.size)
            assertEquals(1, refreshes)
        }

    @Test
    fun `통과하면 weekly_report 채널에 알림 하나를 띄우고 탭하면 그 주 상세로 가며 syncChanges를 건다`() =
        runBlocking {
            assertEquals(Outcome.SHOWN, handler.handle(ready()))
            assertEquals(Outcome.SHOWN, handler.handle(ready()))

            val shown = notifications.allNotifications.single()
            assertEquals(WeeklyReportNotificationPublisher.CHANNEL_ID, shown.channelId)
            assertEquals("지난주 리포트가 나왔어요", shown.extras.getCharSequence("android.text").toString())
            val tap = shadowOf(shown.contentIntent).savedIntent
            assertEquals(
                WeeklyReportNotificationPublisher.DESTINATION_WEEKLY_REPORT,
                tap.getStringExtra(WeeklyReportNotificationPublisher.EXTRA_DESTINATION),
            )
            assertEquals("2026-10-26", tap.getStringExtra(WeeklyReportNotificationPublisher.EXTRA_WEEK_START))
            val channel =
                context
                    .getSystemService(NotificationManager::class.java)
                    .getNotificationChannel(WeeklyReportNotificationPublisher.CHANNEL_ID)
            assertEquals("주간 리포트", channel.name)
            assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
            assertEquals(2, refreshes)
        }

    private fun ready(): Map<String, String> =
        mapOf(
            "schema" to "1",
            "type" to "WEEKLY_REPORT_READY",
            "sentAt" to "2026-11-02T00:00:00Z",
            "accountHint" to HINT,
            "phraseKey" to "weekly_report.ready",
            "weekStart" to "2026-10-26",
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
