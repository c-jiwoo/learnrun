package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.random.Random

/**
 * T185: 제자리에 서서 휴대폰을 흔들면 걸음만 잡히고 Doppler 속도는 거의 없다(2026-11-04 실기기에서 발견).
 * 2분 달린 뒤 3분 서 있는다. 서 있는 동안 위치는 정확도(8m) 안에서 ±2m 흔들리고 걸음은 초당 2보 늘어난다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineStationaryShakeTest {
    private val runSpeed = 10.0 / 3.6

    private class Frame(
        val stopped: Boolean,
        val distanceMeters: Double,
        val movingMs: Long,
        val currentPace: Double?,
    )

    /** 초마다 걸음·위치를 넣고 tick한 뒤 snapshot을 남긴다. [standingSpeed]는 서 있는 동안의 Doppler 속도 잡음 범위다. */
    private suspend fun EngineHarness.standAfterRun(
        standingSpeed: ClosedFloatingPointRange<Double>,
        shake: Boolean = true,
    ): List<Frame> {
        engine.begin()
        val rnd = Random(42)
        var north = 0.0
        var steps = 1_000.0
        return (1L..300L).map { second ->
            clock.advanceTo(second * EngineHarness.SECOND)
            val standing = second > RUN_SECONDS
            if (!standing) {
                north += runSpeed
                steps += 170.0 / 60
            } else if (shake) {
                steps += 2.0
            }
            engine.onSteps(StepReading(second * EngineHarness.SECOND, steps))
            val jitter = if (standing) rnd.nextDouble(-2.0, 2.0) to rnd.nextDouble(-2.0, 2.0) else 0.0 to 0.0
            val speed = if (standing) rnd.nextDouble(standingSpeed.start, standingSpeed.endInclusive) else runSpeed
            engine.onLocation(fix(second, north + jitter.first, jitter.second, speed))
            engine.tick()
            val s = holder.snapshot.value!!
            Frame(s.stopped, s.distanceMeters, s.movingMs, s.currentPaceSecPerKm)
        }
    }

    @Test
    fun `흔들어 걸음만 잡히고 속도가 1kmh 미만이면 멈춤으로 보고 거리·이동 시간이 늘지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            val frames = h.standAfterRun(0.0..0.25)

            val atStand = frames[RUN_SECONDS.toInt() - 1]
            // 3점 중앙값이 느려지고 5초가 차면 멈춘다. 10초 안에는 멈춰야 한다.
            val stoppedFrom = frames.indexOfFirst { it.stopped } + 1
            assertTrue(stoppedFrom in RUN_SECONDS + 1..RUN_SECONDS + 10, "멈춤 ${stoppedFrom}초")
            assertTrue(frames.drop(stoppedFrom).all { it.stopped })
            assertEquals(0.0, frames.last().distanceMeters - atStand.distanceMeters, 0.01)
            assertTrue(frames.last().movingMs - atStand.movingMs <= 10_000, "이동 시간 +${frames.last().movingMs - atStand.movingMs}ms")
            assertTrue(frames.drop(stoppedFrom).all { it.currentPace == null })
            assertEquals(1, h.events.count { it is RunEvent.Paused })
        }

    @Test
    fun `속도 잡음이 1에서 1_5kmh라 걷기로 보더라도 흔들림은 거리에 넣지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            val frames = h.standAfterRun(0.3..0.4)

            val atStand = frames[RUN_SECONDS.toInt() - 1]
            assertEquals(0.0, frames.last().distanceMeters - atStand.distanceMeters, 0.01)
            // 1.5km/h(0.42m/s) 아래 속도는 현재 페이스로 보여 주지 않는다. 5초 평균이 달리던 속도에서 내려오는 데 20초쯤 걸린다.
            assertTrue(frames.drop(RUN_SECONDS.toInt() + 30).all { it.currentPace == null })
        }

    // 바꾸기 전에는 멈춤이 확정되기 전 몇 초 동안의 흔들림이 거리에 들어갔다(약 15m).
    @Test
    fun `흔들지 않고 서 있으면 멈춤이고 멈추기 전 몇 초의 흔들림도 거리에 넣지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            val frames = h.standAfterRun(0.0..0.25, shake = false)

            val atStand = frames[RUN_SECONDS.toInt() - 1]
            assertTrue(frames.last().stopped)
            assertEquals(0.0, frames.last().distanceMeters - atStand.distanceMeters, 0.01)
        }

    @Test
    fun `속도 정확도가 1ms를 넘는 튀는 속도는 현재 페이스에 섞지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(autoPause = true), backgroundScope)
            h.engine.begin()
            var north = 0.0
            var steps = 1_000.0
            val paces = mutableListOf<Double?>()
            for (second in 1L..120L) {
                h.clock.advanceTo(second * EngineHarness.SECOND)
                north += runSpeed
                steps += 170.0 / 60
                h.engine.onSteps(StepReading(second * EngineHarness.SECOND, steps))
                // 10초마다 건물 반사로 8m/s가 튀어 들어오지만 칩은 그 속도의 정확도를 3m/s로 낮게 본다.
                val spike = second % 10 == 0L
                h.engine.onLocation(
                    fix(second, north, 0.0, if (spike) 8.0 else runSpeed, speedAccuracy = if (spike) 3.0 else 0.3),
                )
                h.engine.tick()
                paces +=
                    h.holder.snapshot.value!!
                        .currentPaceSecPerKm
            }

            // 10km/h는 6:00/km다. 튀는 값이 섞이면 4분대까지 빨라진다.
            val steady = paces.drop(20).filterNotNull()
            assertTrue(steady.size >= 90)
            assertTrue(steady.all { it in 350.0..370.0 }, "페이스 ${steady.min()}~${steady.max()}초/km")
        }

    private fun fix(
        second: Long,
        northMeters: Double,
        eastMeters: Double,
        speed: Double,
        speedAccuracy: Double? = null,
    ) = LocationFix(
        elapsedRealtimeNanos = second * EngineHarness.SECOND,
        latitude = BASE_LAT + northMeters / METERS_PER_DEG_LAT,
        longitude = BASE_LON + eastMeters / (METERS_PER_DEG_LAT * cos(BASE_LAT * PI / 180)),
        altitudeMeters = 20.0,
        accuracyMeters = 8.0,
        speedMps = speed,
        speedAccuracyMps = speedAccuracy,
    )

    private companion object {
        const val RUN_SECONDS = 120L
        const val BASE_LAT = 37.5260
        const val BASE_LON = 127.0
        const val METERS_PER_DEG_LAT = 111_320.0
    }
}
