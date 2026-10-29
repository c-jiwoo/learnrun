package com.learnrun.core.data.watch

import android.content.Context
import com.learnrun.core.domain.model.Id
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PendingHeartRateBackfillStoreTest {
    @Test
    fun `새 인스턴스도 계정별 대기 ID를 복구하고 해당 계정만 삭제한다`() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("pending-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val first = Id(UUID.randomUUID())
        val second = Id(UUID.randomUUID())
        val run = Id(UUID.randomUUID())
        PendingHeartRateBackfillStore(prefs).apply {
            add(first, run)
            add(second, run)
        }
        PendingHeartRateBackfillStore(prefs).apply {
            assertEquals(setOf(run), ids(first))
            assertEquals(setOf(run), ids(second))
            clear(first)
        }
        PendingHeartRateBackfillStore(prefs).apply {
            assertTrue(ids(first).isEmpty())
            assertEquals(setOf(run), ids(second))
            remove(second, run)
        }
        assertTrue(PendingHeartRateBackfillStore(prefs).ids(second).isEmpty())
    }
}
