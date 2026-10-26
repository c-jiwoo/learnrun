package com.learnrun.core.data.fatigue

import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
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
}
