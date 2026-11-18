package com.learnrun.core.data.stage

import android.app.Application
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.fixtures.fake.FixedClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 36])
class ClockTickerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val seoul = ZoneId.of("Asia/Seoul")

    @Before
    fun grantReceiverPermission() {
        // API 32 이하에서 AndroidX가 쓰는 앱 전용 권한을 Robolectric 테스트 앱에도 부여한다.
        shadowOf(context).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
    }

    @Test
    fun `구독마다 처음 방출하고 취소하면 receiver와 자정 대기를 해제한다`() =
        runTest {
            val clock = FixedClock(Instant.parse("2026-10-25T14:59:00Z"), seoul)
            val receivers = shadowOf(context).registeredReceivers.size
            var waiting = 0
            val ticker =
                ClockTicker(context, clock) {
                    waiting++
                    try {
                        kotlinx.coroutines.delay(it)
                    } finally {
                        waiting--
                    }
                }
            val flow = ticker.observeNow()
            assertEquals(receivers, shadowOf(context).registeredReceivers.size)
            flow.test {
                assertEquals(clock.now(), awaitItem())
                runCurrent()
                assertEquals(receivers + 1, shadowOf(context).registeredReceivers.size)
                assertEquals(1, waiting)
                flow.test {
                    assertEquals(clock.now(), awaitItem())
                    runCurrent()
                    assertEquals(receivers + 2, shadowOf(context).registeredReceivers.size)
                    assertEquals(2, waiting)
                    cancelAndIgnoreRemainingEvents()
                }
                runCurrent()
                assertEquals(receivers + 1, shadowOf(context).registeredReceivers.size)
                assertEquals(1, waiting)
                cancelAndIgnoreRemainingEvents()
            }
            runCurrent()
            assertEquals(receivers, shadowOf(context).registeredReceivers.size)
            assertEquals(0, waiting)
            broadcast(Intent.ACTION_TIME_CHANGED)
            advanceTimeBy(Duration.ofDays(2).toMillis())
            runCurrent()
            assertEquals(0, waiting)
        }

    @Test
    fun `다음 지역 자정과 그 다음 자정에만 방출한다`() =
        runTest {
            val clock = FixedClock(Instant.parse("2026-10-25T14:59:00Z"), seoul)
            ClockTicker(context, clock).observeNow().test {
                assertEquals(clock.now(), awaitItem())
                advanceTimeBy(59_999)
                expectNoEvents()
                clock.advance(Duration.ofMinutes(1))
                advanceTimeBy(1)
                runCurrent()
                assertEquals(Instant.parse("2026-10-25T15:00:00Z"), awaitItem())
                advanceTimeBy(Duration.ofDays(1).toMillis() - 1)
                expectNoEvents()
                clock.advance(Duration.ofDays(1))
                advanceTimeBy(1)
                runCurrent()
                assertEquals(clock.now(), awaitItem())
            }
        }

    @Test
    fun `DST 시작과 종료일은 23시간과 25시간 뒤의 자정을 기다린다`() =
        runTest {
            val zone = ZoneId.of("America/Los_Angeles")
            for ((start, hours) in listOf("2026-03-08T08:00:00Z" to 23L, "2026-11-01T07:00:00Z" to 25L)) {
                val clock = FixedClock(Instant.parse(start), zone)
                val day = Duration.ofHours(hours)
                ClockTicker(context, clock).observeNow().test {
                    assertEquals(clock.now(), awaitItem())
                    advanceTimeBy(day.toMillis() - 1)
                    expectNoEvents()
                    clock.advance(day)
                    advanceTimeBy(1)
                    runCurrent()
                    assertEquals(clock.now(), awaitItem())
                    assertEquals(0, clock.now().atZone(zone).hour)
                }
            }
        }

    @Test
    fun `시각을 앞으로 바꾸면 즉시 방출하고 앞당겨진 자정으로 다시 예약한다`() =
        runTest {
            val clock = FixedClock(Instant.parse("2026-10-25T14:00:00Z"), seoul)
            ClockTicker(context, clock).observeNow().test {
                awaitItem()
                clock.advance(Duration.ofMinutes(20))
                broadcast(Intent.ACTION_TIME_CHANGED)
                runCurrent()
                assertEquals(clock.now(), awaitItem())
                advanceTimeBy(Duration.ofMinutes(40).toMillis() - 1)
                expectNoEvents()
                clock.advance(Duration.ofMinutes(40))
                advanceTimeBy(1)
                runCurrent()
                assertEquals(clock.now(), awaitItem())
                // 변경 전 예약(60분)이 남아 있으면 여기서 다시 방출된다.
                advanceTimeBy(Duration.ofMinutes(20).toMillis())
                runCurrent()
                expectNoEvents()
            }
        }

    @Test
    fun `시각을 뒤로 바꾸면 이전 자정 대기를 취소한다`() =
        runTest {
            val clock = FixedClock(Instant.parse("2026-10-25T14:00:00Z"), seoul)
            ClockTicker(context, clock).observeNow().test {
                awaitItem()
                clock.advance(Duration.ofHours(-1))
                broadcast(Intent.ACTION_TIME_CHANGED)
                runCurrent()
                assertEquals(clock.now(), awaitItem())
                advanceTimeBy(Duration.ofHours(1).toMillis())
                runCurrent()
                expectNoEvents()
                clock.advance(Duration.ofHours(2))
                advanceTimeBy(Duration.ofHours(1).toMillis())
                runCurrent()
                assertEquals(clock.now(), awaitItem())
            }
        }

    @Test
    fun `같은 시각의 시간대 변경도 방출하고 새 지역 자정으로 대기를 바꾼다`() =
        runTest {
            val clock = FixedClock(Instant.parse("2026-10-25T14:00:00Z"), seoul)
            ClockTicker(context, clock).observeNow().test {
                val initial = awaitItem()
                clock.moveTo(ZoneId.of("America/Los_Angeles"))
                broadcast(Intent.ACTION_TIMEZONE_CHANGED)
                runCurrent()
                assertEquals(initial, awaitItem())
                advanceTimeBy(Duration.ofHours(1).toMillis())
                runCurrent()
                expectNoEvents()
                clock.advance(Duration.ofHours(17))
                advanceTimeBy(Duration.ofHours(16).toMillis())
                runCurrent()
                assertEquals(clock.now(), awaitItem())
                assertEquals(0, clock.now().atZone(clock.zoneId()).hour)
            }
        }

    private fun broadcast(action: String) {
        context.sendBroadcast(Intent(action))
        shadowOf(Looper.getMainLooper()).idle()
    }
}
