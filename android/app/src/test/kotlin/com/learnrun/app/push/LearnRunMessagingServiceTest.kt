package com.learnrun.app.push

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.auth.StoredAccountOpener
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

// 018 T068: WEEKLY_REPORT_READY는 WeeklyReportPushHandler로 넘기고, 친구 알림(014 제거)을 포함한 다른 type은 무시한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LearnRunMessagingServiceTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val owner = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00001476"))
    private val clock = FixedClock(Instant.parse("2026-10-27T09:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val weeklyAuth = CountingAuth()
    private val service =
        LearnRunMessagingService().apply {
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
    fun `WEEKLY_REPORT_READY가 아닌 type은 처리하지 않는다`() {
        assertFalse(service.handle(mapOf("schema" to "1", "type" to "ENGAGEMENT_REMINDER")))
        assertFalse(service.handle(emptyMap()))
        assertFalse(service.handle(friendRun()))
        assertEquals(0, weeklyAuth.sessionReads)
    }

    @Test
    fun `WEEKLY_REPORT_READY는 주간 리포트 처리로 넘긴다`() {
        assertTrue(service.handle(weeklyReady()))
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

    // 014가 보내던 친구 알림. 친구 기능을 지운 뒤에도 서버에 남은 메시지가 올 수 있다.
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
