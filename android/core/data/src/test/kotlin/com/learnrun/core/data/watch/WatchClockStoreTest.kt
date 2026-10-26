package com.learnrun.core.data.watch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.domain.model.Id
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WatchClockStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("watch-clock-test", Context.MODE_PRIVATE)
    private val second = 1_000_000_000L

    private fun run(n: Int) = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d%08d".format(n)))

    @Test
    fun `워치 시각을 보정값과 기준 시각으로 phone 시각에 맞춘다`() {
        val anchor =
            WatchClockAnchor(offsetNanos = 3 * second, phoneElapsedNanos = 100 * second, phoneAt = Instant.parse("2026-10-23T06:00:00Z"))

        assertEquals(Instant.parse("2026-10-23T06:00:30Z"), anchor.toInstant(133 * second))
    }

    @Test
    fun `앱을 다시 띄워도 run별 보정값과 ACK가 남는다`() {
        val anchor = WatchClockAnchor(3 * second, 100 * second, Instant.parse("2026-10-23T06:00:00Z"))
        WatchClockStore(prefs).apply {
            saveClock(run(1), anchor)
            saveAck(run(1), 41)
            saveAck(run(1), 12)
        }

        val reloaded = WatchClockStore(prefs)

        assertEquals(anchor, reloaded.clock(run(1)))
        assertEquals(41L, reloaded.ackedThrough(run(1)))
    }

    @Test
    fun `최근에 쓴 run만 남긴다`() {
        WatchClockStore(prefs, maxRuns = 2).apply {
            saveAck(run(1), 1)
            saveAck(run(2), 2)
            saveAck(run(1), 3)
            saveAck(run(3), 4)
        }

        val reloaded = WatchClockStore(prefs, maxRuns = 2)

        assertNull(reloaded.ackedThrough(run(2)))
        assertEquals(3L, reloaded.ackedThrough(run(1)))
        assertEquals(4L, reloaded.ackedThrough(run(3)))
    }
}
