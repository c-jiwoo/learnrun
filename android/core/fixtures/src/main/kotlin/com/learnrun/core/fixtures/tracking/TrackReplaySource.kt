package com.learnrun.core.fixtures.tracking

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.PressureAltitude
import com.learnrun.core.domain.tracking.StepReading
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** quickstart 재생 스트림 이름. */
enum class ReplayStream {
    TRACK_400M_5LAPS,
    TUNNEL_60S,
    SIGNAL_WAIT_30S,
    WEST_WIND_6MPS,
    SPRINT_THEN_EASY,
    SWAY_1MIN,
    CADENCE_LOW_40PCT,
    HILL_5PCT_1KM,
    LONG_RUN_6H,
}

/**
 * 재생할 위치·걸음·기압 고도와 시작 때 날씨. 시각은 모두 시작 시점 elapsedRealtime 0 기준 나노초다.
 * [expectedDistanceMeters]는 신호가 끊긴 구간을 메우지 않았을 때 맞아야 할 거리다.
 */
class ReplayTrack(
    val stream: ReplayStream,
    val durationMs: Long,
    val fixes: Sequence<LocationFix>,
    val steps: Sequence<StepReading>,
    val pressure: Sequence<PressureAltitude>,
    val weather: List<WeatherHour>,
    val expectedDistanceMeters: Double,
)

/**
 * 테스트용 시계. [Clock]의 wall clock과 [MonotonicClock]의 elapsedRealtime을 따로 움직여 기기 시각 변경(FR-011)과 재부팅을 재현한다.
 */
class ReplayClock(
    private val startedAt: Instant = TrackReplaySource.DEFAULT_START,
    private val zone: ZoneId = ZoneId.of("Asia/Seoul"),
    private var boot: Int = 1,
) : Clock,
    MonotonicClock {
    private var nanos = 0L
    private var wallOffset = Duration.ZERO

    override fun now(): Instant = startedAt.plusNanos(nanos).plus(wallOffset)

    override fun zoneId(): ZoneId = zone

    override fun elapsedRealtimeNanos(): Long = nanos

    override fun bootCount(): Int = boot

    fun advanceMs(ms: Long) {
        nanos += ms * 1_000_000
    }

    fun advanceTo(elapsedNanos: Long) {
        require(elapsedNanos >= nanos) { "elapsedRealtime은 거꾸로 가지 않는다" }
        nanos = elapsedNanos
    }

    /** 기기 시각만 바꾼다. elapsedRealtime은 그대로다. */
    fun shiftWallClock(by: Duration) {
        wallOffset = wallOffset.plus(by)
    }

    /** 재부팅. elapsedRealtime이 0에서 다시 시작하고 boot count가 오른다. wall clock은 [downtime]만큼 더 흐른다. */
    fun reboot(downtime: Duration) {
        wallOffset = wallOffset.plusNanos(nanos).plus(downtime)
        nanos = 0
        boot += 1
    }
}

/**
 * 006 규칙 테스트용 위치·센서 재생 스트림(plan Testing). 같은 이름이면 늘 같은 값을 낸다(seed 고정).
 * 경로는 기준점 둘레의 평면 좌표(m)를 위경도로 바꿔 만들고, 1초에 한 점을 낸다.
 */
object TrackReplaySource {
    val DEFAULT_START: Instant = Instant.parse("2026-10-20T06:00:00Z")

    /** 7:00/km. */
    const val EASY_SPEED_MPS = 1000.0 / 420

    // 서울 여의도 근처. 위도 1도 ≈ 111,320m.
    private const val BASE_LAT = 37.5260
    private const val BASE_LON = 126.9250
    private const val METERS_PER_DEG_LAT = 111_320.0
    private val metersPerDegLon = METERS_PER_DEG_LAT * cos(BASE_LAT * PI / 180)
    private const val SEC = 1_000_000_000L
    private const val RUN_SPM = 170.0

    fun load(stream: ReplayStream): ReplayTrack =
        when (stream) {
            ReplayStream.TRACK_400M_5LAPS -> {
                track400m()
            }

            // 북쪽으로 2.5m/s 300초. 120~179초 60초 동안 위치가 없다.
            ReplayStream.TUNNEL_60S -> {
                legs(stream, listOf(Leg(300, 2.5, 0.0)), gapSeconds = 120..179)
            }

            // 동쪽으로 120초 달리고 30초 신호 대기(속도 0, 걸음 없음, 제자리 흔들림) 뒤 120초 더 달린다.
            ReplayStream.SIGNAL_WAIT_30S -> {
                legs(
                    stream,
                    listOf(Leg(120, 2.5, 90.0), Leg(30, 0.0, 90.0, spm = 0.0), Leg(120, 2.5, 90.0)),
                    jitterMeters = 1.0,
                )
            }

            // 서풍 6m/s. 서쪽으로 300m 간 뒤 동쪽으로 300m 돌아온다.
            ReplayStream.WEST_WIND_6MPS -> {
                legs(
                    stream,
                    listOf(Leg(120, 2.5, 270.0), Leg(120, 2.5, 90.0)),
                    weather = listOf(WeatherHour(DEFAULT_START, windSpeedMps = 6.0, windDirectionDegrees = 270.0)),
                )
            }

            // 목표 7:00~7:30 기준. 5:30/km로 120초 뒤 7:15/km로 300초.
            ReplayStream.SPRINT_THEN_EASY -> {
                legs(stream, listOf(Leg(120, 1000.0 / 330, 0.0), Leg(300, 1000.0 / 435, 0.0)))
            }

            // 7:15/km로 120초 뒤, 8초마다 6:40/km와 8:00/km를 오가는 96초. 10초 넘게 한 상태로 머물지 않는다.
            ReplayStream.SWAY_1MIN -> {
                val swing = (0 until 12).map { Leg(8, if (it % 2 == 0) 1000.0 / 400 else 1000.0 / 480, 0.0) }
                legs(stream, listOf(Leg(120, 1000.0 / 435, 0.0)) + swing)
            }

            // 600초 중 앞 360초는 170SPM, 뒤 240초(40%)는 100SPM.
            ReplayStream.CADENCE_LOW_40PCT -> {
                legs(stream, listOf(Leg(360, 2.5, 0.0), Leg(240, 2.5, 0.0, spm = 100.0)))
            }

            // 수평 1km를 2.5m/s로, 경사 5%(고도 +50m). 기압 고도도 같이 낸다.
            ReplayStream.HILL_5PCT_1KM -> {
                legs(stream, listOf(Leg(400, 2.5, 0.0, gradePercent = 5.0)), withPressure = true)
            }

            ReplayStream.LONG_RUN_6H -> {
                longRun()
            }
        }

    /** [seconds]초 동안 같은 속도(m/s)·진행 방위(도, 북 0 시계방향)·걸음 SPM·경사(%)로 가는 직선 구간. */
    class Leg(
        val seconds: Int,
        val speedMps: Double,
        val headingDegrees: Double,
        val spm: Double = RUN_SPM,
        val gradePercent: Double = 0.0,
    )

    /** [legs]를 1Hz 위치로 만든다. [gapSeconds] 안의 초는 위치를 내지 않는다(터널). */
    fun legs(
        stream: ReplayStream,
        legs: List<Leg>,
        weather: List<WeatherHour> = emptyList(),
        gapSeconds: IntRange? = null,
        jitterMeters: Double = 0.2,
        accuracyMeters: Double = 4.0,
        withPressure: Boolean = false,
    ): ReplayTrack {
        val random = Random(stream.ordinal)
        val fixes = mutableListOf<LocationFix>()
        val steps = mutableListOf<StepReading>()
        val pressure = mutableListOf<PressureAltitude>()
        var x = 0.0
        var y = 0.0
        var altitude = 10.0
        var totalSteps = 1_000.0
        var second = 0
        var expected = 0.0
        var previousFixSecond: Int? = null
        var previousSpeed = 0.0
        legs.forEach { leg ->
            repeat(leg.seconds) {
                val nanos = second * SEC
                if (gapSeconds?.contains(second) != true) {
                    val jitterX = random.nextDouble(-1.0, 1.0) * jitterMeters
                    val jitterY = random.nextDouble(-1.0, 1.0) * jitterMeters
                    fixes += fix(nanos, x + jitterX, y + jitterY, altitude, accuracyMeters, leg.speedMps)
                    if (withPressure) pressure += PressureAltitude(nanos, altitude)
                    // 신호가 끊긴 뒤 첫 점까지는 거리를 메우지 않는다.
                    if (previousFixSecond == second - 1) expected += previousSpeed
                    previousFixSecond = second
                }
                steps += StepReading(nanos, totalSteps)
                val rad = leg.headingDegrees * PI / 180
                x += sin(rad) * leg.speedMps
                y += cos(rad) * leg.speedMps
                altitude += leg.speedMps * leg.gradePercent / 100
                previousSpeed = leg.speedMps
                totalSteps += leg.spm / 60
                second += 1
            }
        }
        return ReplayTrack(
            stream = stream,
            durationMs = second * 1_000L,
            fixes = fixes.asSequence(),
            steps = steps.asSequence(),
            pressure = pressure.asSequence(),
            weather = weather,
            expectedDistanceMeters = expected,
        )
    }

    private fun fix(
        nanos: Long,
        x: Double,
        y: Double,
        altitude: Double,
        accuracy: Double,
        speed: Double,
    ) = LocationFix(
        elapsedRealtimeNanos = nanos,
        latitude = BASE_LAT + y / METERS_PER_DEG_LAT,
        longitude = BASE_LON + x / metersPerDegLon,
        altitudeMeters = altitude,
        accuracyMeters = accuracy,
        speedMps = speed,
    )

    // 400m 트랙 5바퀴, 7:00/km. 둘레 400m 원을 1초마다 같은 각도로 돈다.
    private fun track400m(): ReplayTrack {
        val random = Random(ReplayStream.TRACK_400M_5LAPS.ordinal)
        val radius = 400.0 / (2 * PI)
        val seconds = (2_000.0 / EASY_SPEED_MPS).toInt()
        val angularSpeed = EASY_SPEED_MPS / radius
        val fixes = mutableListOf<LocationFix>()
        val steps = mutableListOf<StepReading>()
        for (second in 0..seconds) {
            val angle = angularSpeed * second
            val x = radius * sin(angle) + random.nextDouble(-0.2, 0.2)
            val y = radius * (1 - cos(angle)) + random.nextDouble(-0.2, 0.2)
            fixes += fix(second * SEC, x, y, 10.0, 4.0, EASY_SPEED_MPS)
            steps += StepReading(second * SEC, 1_000.0 + second * RUN_SPM / 60)
        }
        return ReplayTrack(
            stream = ReplayStream.TRACK_400M_5LAPS,
            durationMs = seconds * 1_000L,
            fixes = fixes.asSequence(),
            steps = steps.asSequence(),
            pressure = emptySequence(),
            weather = emptyList(),
            expectedDistanceMeters = 2_000.0,
        )
    }

    // 6시간(21,600점). 둘레 1km 원을 7:00/km로 돈다. 메모리를 덜 쓰도록 점을 읽을 때 만든다.
    private fun longRun(): ReplayTrack {
        val seconds = 6 * 60 * 60
        val radius = 1_000.0 / (2 * PI)
        val angularSpeed = EASY_SPEED_MPS / radius
        val fixes =
            (0 until seconds).asSequence().map { second ->
                val angle = angularSpeed * second
                fix(second * SEC, radius * sin(angle), radius * (1 - cos(angle)), 10.0, 4.0, EASY_SPEED_MPS)
            }
        val steps = (0 until seconds).asSequence().map { second -> StepReading(second * SEC, 1_000.0 + second * RUN_SPM / 60) }
        return ReplayTrack(
            stream = ReplayStream.LONG_RUN_6H,
            durationMs = seconds * 1_000L,
            fixes = fixes,
            steps = steps,
            pressure = emptySequence(),
            weather = emptyList(),
            expectedDistanceMeters = EASY_SPEED_MPS * (seconds - 1),
        )
    }
}
