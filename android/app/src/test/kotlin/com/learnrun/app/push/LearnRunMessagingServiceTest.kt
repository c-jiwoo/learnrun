package com.learnrun.app.push

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.auth.StoredAccountOpener
import com.learnrun.core.data.friends.FriendNotificationPublisher
import com.learnrun.core.data.friends.FriendPushHandler
import com.learnrun.core.data.weeklyreport.WeeklyReportNotificationPublisher
import com.learnrun.core.data.weeklyreport.WeeklyReportPushHandler
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.port.AuthRepository
import com.learnrun.core.domain.port.DeletionChallenge
import com.learnrun.core.domain.port.DeletionReceipt
import com.learnrun.core.domain.port.GoogleCredential
import com.learnrun.core.domain.port.Session
import com.learnrun.core.domain.port.SignupInput
import com.learnrun.core.domain.port.UnsyncedPolicy
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.Optional
import java.util.UUID

// T076: FRIEND_ type만 FriendPushHandler로 넘기고, 모르는 type·schema는 무시한다.
// 018 T068: WEEKLY_REPORT_READY는 WeeklyReportPushHandler로 넘긴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LearnRunMessagingServiceTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00001476"))
    private val clock = FixedClock(Instant.parse("2026-10-27T09:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val auth = CountingAuth()
    private val weeklyAuth = CountingAuth()
    private val service =
        LearnRunMessagingService().apply {
            friendPushHandler =
                FriendPushHandler(
                    auth,
                    InMemoryProfileRepository(owner, clock, SeededIdGenerator(1476)),
                    FakePermissionStateProvider(clock),
                    FriendNotificationPublisher(context),
                ) {}
            weeklyReportPushHandler =
                WeeklyReportPushHandler(
                    weeklyAuth,
                    Optional.of(StoredAccountOpener { true }),
                    InMemoryProfileRepository(owner, clock, SeededIdGenerator(1868)),
                    FakePermissionStateProvider(clock),
                    WeeklyReportNotificationPublisher(context),
                ) {}
        }

    @Test
    fun `FRIEND_ type만 친구 push 처리로 넘긴다`() {
        assertFalse(service.handle(mapOf("schema" to "1", "type" to "ENGAGEMENT_REMINDER")))
        assertFalse(service.handle(emptyMap()))
        assertEquals(0, auth.sessionReads)

        assertTrue(service.handle(friendRun()))
        assertEquals(1, auth.sessionReads)
    }

    @Test
    fun `모르는 schema는 친구 처리 안에서 계정 확인 전에 버린다`() {
        assertTrue(service.handle(friendRun() + ("schema" to "2")))
        assertEquals(0, auth.sessionReads)
    }

    @Test
    fun `WEEKLY_REPORT_READY는 주간 리포트 처리로 넘긴다`() {
        assertTrue(service.handle(weeklyReady()))
        assertEquals(0, auth.sessionReads)
        assertEquals(1, weeklyAuth.sessionReads)

        assertTrue(service.handle(friendRun()))
        assertEquals(1, weeklyAuth.sessionReads)
    }

    private fun weeklyReady() =
        mapOf(
            "schema" to "1",
            "type" to "WEEKLY_REPORT_READY",
            "sentAt" to "2026-11-02T00:00:00Z",
            "accountHint" to "0123456789abcdef",
            "phraseKey" to "weekly_report.ready",
            "weekStart" to "2026-10-26",
        )

    private fun friendRun() =
        mapOf(
            "schema" to "1",
            "type" to "FRIEND_RUN_FINISHED",
            "sentAt" to "2026-10-27T09:00:00Z",
            "accountHint" to "0123456789abcdef",
            "phraseKey" to "friend.run_finished.today",
            "nickname" to "민지",
            "minutes" to "32",
        )

    private inner class CountingAuth : AuthRepository {
        var sessionReads = 0

        override fun observeSession(): Flow<Session?> {
            sessionReads++
            return flowOf(Session(owner, "ffffffffffffffff"))
        }

        override suspend fun signIn(
            credential: GoogleCredential,
            signup: SignupInput?,
        ): DomainResult<Session> = error("not used")

        override suspend fun logout(policy: UnsyncedPolicy): DomainResult<Unit> = error("not used")

        override suspend fun requestDeletion(): DomainResult<DeletionChallenge> = error("not used")

        override suspend fun confirmDeletion(token: String): DomainResult<DeletionReceipt> = error("not used")
    }
}
