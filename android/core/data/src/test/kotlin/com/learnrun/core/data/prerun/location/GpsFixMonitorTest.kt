package com.learnrun.core.data.prerun.location

import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PreRunGpsReading
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.prerun.FakeLocationUpdates
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** 수집 수명이 실제 위치 요청 수명이다. UI의 STARTED/STOPPED 연결은 feature 테스트에서도 검증한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class GpsFixMonitorTest {
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))

    @Test
    fun `위치 요청 예외는 준비 완료로 숨기지 않고 권한 상태와 오류로 알린다`() =
        runTest {
            val source = FakeLocationUpdates()
            val locations =
                object : LocationUpdates by source {
                    override fun fixes(): Flow<LocationFix> = fixes {}

                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow { throw SecurityException("location permission revoked") }
                }
            val permissions = FakePermissionStateProvider(clock)
            permissions.updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
            val monotonic =
                object : MonotonicClock {
                    override fun elapsedRealtimeNanos() = testScheduler.currentTime * 1_000_000L

                    override fun bootCount() = 1
                }
            val readings = mutableListOf<PreRunGpsReading>()
            backgroundScope.launch { GpsFixMonitor(locations, permissions, monotonic).observe(RunMode.PHONE).collect { readings += it } }
            runCurrent()
            assertEquals(GpsStatus.PERMISSION_REQUIRED, readings.last().status)
            assertNotNull(readings.last().error)
            assertEquals(null, readings.last().lastFix)
        }

    @Test
    fun `권한 외 위치 요청 오류는 탐색을 이어 가 SLOW로 바꾸고 잠시 뒤 다시 구독한다`() =
        runTest {
            val source = FakeLocationUpdates()
            var attempts = 0
            val locations =
                object : LocationUpdates by source {
                    override fun fixes(): Flow<LocationFix> = fixes {}

                    // 재시도는 같은 Flow를 다시 수집하므로 수집할 때마다 센다.
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow {
                            attempts += 1
                            if (attempts < 20) throw IllegalStateException("registration failed")
                            emitAll(source.fixes(onRegistered))
                        }
                }
            val permissions = FakePermissionStateProvider(clock)
            permissions.updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
            val monotonic =
                object : MonotonicClock {
                    override fun elapsedRealtimeNanos() = testScheduler.currentTime * 1_000_000L

                    override fun bootCount() = 1
                }
            val readings = mutableListOf<PreRunGpsReading>()
            backgroundScope.launch { GpsFixMonitor(locations, permissions, monotonic).observe(RunMode.PHONE).collect { readings += it } }
            runCurrent()
            assertEquals(GpsStatus.SEARCHING, readings.last().status)
            assertNotNull(readings.last().error)

            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(GpsStatus.SLOW, readings.last().status)
            assertTrue(attempts > 1)

            // 등록이 다시 되면 오류를 지우고 fix로 판정한다.
            advanceTimeBy(40_000)
            runCurrent()
            assertEquals(1, source.fixSubscribers.value)
            source.emit(FakeLocationUpdates.fix(15.0, testScheduler.currentTime * 1_000_000L))
            runCurrent()
            assertEquals(GpsStatus.READY, readings.last().status)
            assertEquals(null, readings.last().error)
        }

    @Test
    fun `수집 중에만 위치를 구독하고 취소하면 즉시 해제한다`() =
        runTest {
            val locations = FakeLocationUpdates()
            val permissions = FakePermissionStateProvider(clock)
            permissions.updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
            val monotonic =
                object : MonotonicClock {
                    override fun elapsedRealtimeNanos() = testScheduler.currentTime * 1_000_000L

                    override fun bootCount() = 1
                }
            val monitor = GpsFixMonitor(locations, permissions, monotonic)
            assertEquals(0, locations.fixSubscribers.value)
            val readings = mutableListOf<PreRunGpsReading>()
            val job = backgroundScope.launch { monitor.observe(RunMode.PHONE).collect { readings += it } }
            runCurrent()
            assertEquals(1, locations.fixSubscribers.value)
            assertEquals(GpsStatus.SEARCHING, readings.last().status)
            locations.emit(FakeLocationUpdates.fix(15.0, 0))
            runCurrent()
            assertEquals(GpsStatus.READY, readings.last().status)
            advanceTimeBy(17_000)
            runCurrent()
            assertEquals(GpsStatus.SEARCHING, readings.last().status)
            job.cancelAndJoin()
            assertEquals(0, locations.fixSubscribers.value)
        }

    @Test
    fun `워치만과 권한 없음은 위치를 구독하지 않고 권한 복구 뒤 새로 탐색한다`() =
        runTest {
            val locations = FakeLocationUpdates()
            val permissions = FakePermissionStateProvider(clock)
            val monotonic =
                object : MonotonicClock {
                    override fun elapsedRealtimeNanos() = testScheduler.currentTime * 1_000_000L

                    override fun bootCount() = 1
                }
            val monitor = GpsFixMonitor(locations, permissions, monotonic)
            val readings = mutableListOf<PreRunGpsReading>()
            val watch = backgroundScope.launch { monitor.observe(RunMode.WATCH).collect { readings += it } }
            runCurrent()
            assertEquals(GpsStatus.NOT_USED, readings.last().status)
            assertEquals(0, permissions.refreshCount)
            assertEquals(0, locations.fixSubscribers.value)
            watch.cancelAndJoin()
            backgroundScope.launch { monitor.observe(RunMode.PHONE).collect { readings += it } }
            runCurrent()
            assertEquals(GpsStatus.PERMISSION_REQUIRED, readings.last().status)
            assertEquals(0, locations.fixSubscribers.value)
            permissions.updateOs { it.copy(location = LocationPermission.WHILE_IN_USE) }
            permissions.refresh()
            runCurrent()
            assertEquals(1, locations.fixSubscribers.value)
            advanceTimeBy(60_000)
            runCurrent()
            assertEquals(GpsStatus.SLOW, readings.last().status)
            locations.setAvailability(LocationAvailability.OFF)
            runCurrent()
            assertEquals(GpsStatus.LOCATION_OFF, readings.last().status)
            assertEquals(0, locations.fixSubscribers.value)
            locations.setAvailability(LocationAvailability.AVAILABLE)
            runCurrent()
            assertEquals(GpsStatus.SEARCHING, readings.last().status)
        }
}
