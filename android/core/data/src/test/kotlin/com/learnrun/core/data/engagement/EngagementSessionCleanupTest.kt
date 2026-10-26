package com.learnrun.core.data.engagement

import com.learnrun.core.domain.engagement.ReminderScheduler
import com.learnrun.core.domain.engagement.RescheduleReason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

// T073: 로그아웃·계정 삭제·세션 거절로 토큰이 지워지면 이 기기 예약을 취소하고 표시 중 알림을 내린다. 처음부터 로그아웃 상태면 하지 않는다.
@OptIn(ExperimentalCoroutinesApi::class)
class EngagementSessionCleanupTest {
    private val scheduler = RecordingScheduler()
    private var cancelledShown = 0

    @Test
    fun `로그인 상태에서 토큰이 지워지면 한 번 정리한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val signedIn = MutableStateFlow(true)
            EngagementSessionCleanup(signedIn, scheduler, { cancelledShown++ }, backgroundScope).install()

            signedIn.value = false

            assertEquals(1, scheduler.cancelled)
            assertEquals(1, cancelledShown)
        }

    @Test
    fun `처음부터 로그아웃 상태면 정리하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val signedIn = MutableStateFlow(false)
            EngagementSessionCleanup(signedIn, scheduler, { cancelledShown++ }, backgroundScope).install()

            signedIn.value = true

            assertEquals(0, scheduler.cancelled)
            assertEquals(0, cancelledShown)
        }

    private class RecordingScheduler : ReminderScheduler {
        var cancelled = 0

        override suspend fun reschedule(reason: RescheduleReason) = Unit

        override suspend fun cancelAll() {
            cancelled++
        }
    }
}
