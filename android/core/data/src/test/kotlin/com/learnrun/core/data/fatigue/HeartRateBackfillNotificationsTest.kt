package com.learnrun.core.data.fatigue

import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class HeartRateBackfillNotificationsTest {
    @Test
    fun producerDoesNotWaitForSubscriberWhenBufferIsFull() =
        runTest {
            val notifications = HeartRateBackfillNotificationsImpl()
            withTimeout(1_000) {
                repeat(1_000) { notifications.notifyStored(Id(UUID(0, it.toLong()))) }
            }
        }

    /** 008 `HeartRateBackfillListener`와 007 구간 심박 재계산이 같은 알림을 각각 받는다. */
    @Test
    fun everySubscriberReceivesTheSameNotification() =
        runTest {
            val notifications = HeartRateBackfillNotificationsImpl()
            val runId = Id(UUID(0, 7))
            val fatigue = async(start = CoroutineStart.UNDISPATCHED) { notifications.events.first() }
            val interval = async(start = CoroutineStart.UNDISPATCHED) { notifications.events.first() }

            notifications.notifyStored(runId)

            assertEquals(runId, withTimeout(1_000) { fatigue.await() })
            assertEquals(runId, withTimeout(1_000) { interval.await() })
        }
}
