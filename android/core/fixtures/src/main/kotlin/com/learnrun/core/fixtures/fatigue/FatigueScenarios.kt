package com.learnrun.core.fixtures.fatigue

import com.learnrun.core.domain.fatigue.CheckInSummary
import com.learnrun.core.domain.fatigue.FatigueContext
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.CheckIn
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 재생 시나리오 하나. [run]은 종료된 기록이고 [profile]은 같은 owner의 프로필이다. */
data class FatigueScenario(
    val name: String,
    val run: RunRecord,
    val profile: UserProfile,
) {
    /** 출발 때 고정하는 판정 맥락. 직전 기록 값은 없다고 본다. */
    fun context(): FatigueContext =
        FatigueContext(
            runId = run.id,
            runKind = run.kind,
            mode = run.mode,
            startedAt = run.startedAt,
            experience = profile.experience,
            birthYear = profile.birthYear,
            checkIn = run.checkIn?.let { CheckInSummary(pain = it.pain, fatigue = it.fatigue) },
            previousPerceivedExertion = null,
            previousStagePassed = null,
        )
}

/** 이동 시간 [durationMs] 동안 같은 값으로 달리는 구간. 값은 표본이며 008 판정 규칙이 아니다. */
data class FatiguePhase(
    val durationMs: Long,
    val paceSecPerKm: Double,
    val cadenceSpm: Double? = null,
    val heartRateBpm: Int? = null,
)

enum class FatigueGapKind {
    AUTO_PAUSE,
    MANUAL_PAUSE,
    STOPPED,
    APP_GAP,
}

/** 이동 시간 [atMovingMs]에 끼어드는 비이동 구간. 일시정지는 pauses, 멈춤·앱 공백은 segments로 간다. */
data class FatigueGap(
    val atMovingMs: Long,
    val durationMs: Long,
    val kind: FatigueGapKind,
)

/**
 * 008 재생 시나리오 builder. 001 [SampleRunGenerator] 기록(기본 MAINTENANCE)의 start·report 영역을 그대로 두고 tracking만
 * [phases]로 다시 만든다. 경로는 북쪽으로 곧게 뻗은 선이고, [altitude]가 true면 고도가 평평해 GAP 페이스가 원 페이스와 같다.
 */
class FatigueRunBuilder internal constructor() {
    var baseScenario: SampleScenario = SampleScenario.MAINTENANCE
    var runKind: RunKind = RunKind.MAINTENANCE
    val phases = mutableListOf<FatiguePhase>()
    val gaps = mutableListOf<FatigueGap>()

    // 이동 시간 기준 신호 끊김 구간. 이 안에서는 경로 점을 남기지 않는다.
    val signalLost = mutableListOf<LongRange>()
    var altitude: Boolean = true
    var cadenceSource: CadenceSource? = CadenceSource.PHONE
    var heartRateSource: HeartRateSource = HeartRateSource.WATCH_LIVE
    var sampleIntervalMs: Long = 1_000L

    // 체크인. null이면 기본 기록 값을 쓴다.
    var checkInPain: Boolean? = null
    var checkInFatigue: Int? = null
    var experience: Experience? = Experience.CURRENT
    var birthYear: Int? = null

    fun phase(
        minutes: Double,
        paceSecPerKm: Double,
        cadenceSpm: Double? = null,
        heartRateBpm: Int? = null,
    ) {
        phases += FatiguePhase((minutes * MINUTE_MS).toLong(), paceSecPerKm, cadenceSpm, heartRateBpm)
    }

    // 인터벌 구간(종류, 이동 시간 시작, 길이). [segment]로 더한다.
    private val plannedSegments = mutableListOf<Triple<IntervalKind, Long, Long>>()

    /** 인터벌 구간 하나. 같은 길이의 [phase]도 함께 더한다. */
    fun segment(
        kind: IntervalKind,
        minutes: Double,
        paceSecPerKm: Double,
        cadenceSpm: Double? = null,
    ) {
        plannedSegments += Triple(kind, phases.sumOf { it.durationMs }, (minutes * MINUTE_MS).toLong())
        phase(minutes, paceSecPerKm, cadenceSpm)
    }

    fun gap(
        atMinutes: Double,
        seconds: Long,
        kind: FatigueGapKind,
    ) {
        gaps += FatigueGap((atMinutes * MINUTE_MS).toLong(), seconds * 1_000L, kind)
    }

    internal fun build(name: String): FatigueScenario {
        val bundle = SampleRunGenerator.generate(baseScenario, FatigueScenarios.SEED, FatigueScenarios.clock(), FatigueScenarios.OWNER)
        val base = bundle.runs.first { it.kind == runKind && !it.inProgress }
        val run = base.withTracking()
        val profile = bundle.profile.copy(experience = experience, birthYear = birthYear)
        return FatigueScenario(name, run, profile)
    }

    private fun RunRecord.withTracking(): RunRecord {
        val timeline = Timeline(startedAt, gaps.sortedBy { it.atMovingMs })
        val totalMovingMs = phases.sumOf { it.durationMs }
        val routePoints = mutableListOf<RoutePoint>()
        val cadenceSamples = mutableListOf<CadenceSample>()
        val heartRateSamples = mutableListOf<HeartRateSample>()
        var distance = 0.0
        var moving = 0L
        var previous = 0L
        while (moving <= totalMovingMs) {
            val phase = phaseAt(moving)
            distance += (moving - previous) / phase.paceSecPerKm
            previous = moving
            val at = timeline.wall(moving)
            if (signalLost.none { moving in it }) {
                routePoints +=
                    RoutePoint(
                        seq = routePoints.size,
                        at = at,
                        latitude = START_LAT + distance / METERS_PER_DEGREE,
                        longitude = START_LON,
                        altitudeMeters = if (altitude) FLAT_ALTITUDE_METERS else null,
                        accuracyMeters = 4.0,
                    )
            }
            val source = cadenceSource
            if (source != null && phase.cadenceSpm != null) {
                cadenceSamples += CadenceSample(cadenceSamples.size, at, phase.cadenceSpm, source)
            }
            phase.heartRateBpm?.let {
                heartRateSamples += HeartRateSample(heartRateSamples.size, at, it, trusted = true, source = heartRateSource)
            }
            moving += sampleIntervalMs
        }
        val endedAt = timeline.wall(totalMovingMs)
        val pauses =
            gaps
                .filter { it.kind == FatigueGapKind.AUTO_PAUSE || it.kind == FatigueGapKind.MANUAL_PAUSE }
                .map {
                    val start = timeline.gapStart(it)
                    Pause(
                        start,
                        start.plusMillis(it.durationMs),
                        if (it.kind ==
                            FatigueGapKind.AUTO_PAUSE
                        ) {
                            PauseKind.AUTO
                        } else {
                            PauseKind.MANUAL
                        },
                    )
                }
        val segments =
            buildList {
                gaps.forEach { gap ->
                    val kind =
                        when (gap.kind) {
                            FatigueGapKind.STOPPED -> TrackSegmentKind.STOPPED_EXCLUDED
                            FatigueGapKind.APP_GAP -> TrackSegmentKind.APP_GAP
                            else -> return@forEach
                        }
                    val start = timeline.gapStart(gap)
                    add(Triple(kind, start, start.plusMillis(gap.durationMs)))
                }
                signalLost.forEach { add(Triple(TrackSegmentKind.SIGNAL_LOST, timeline.wall(it.first), timeline.wall(it.last))) }
            }.sortedBy { it.second }
                .mapIndexed { seq, (kind, start, end) -> TrackSegment(seq, kind, start, end, null, null, announced = false) }
        val checkIn =
            checkIn?.let {
                CheckIn(
                    runId = id,
                    pain = checkInPain ?: it.pain,
                    painArea = null,
                    painAreas =
                        if (checkInPain == true) {
                            listOf("KNEE")
                        } else if (checkInPain == false) {
                            emptyList()
                        } else {
                            it.painAreas
                        },
                    fatigue = checkInFatigue ?: it.fatigue,
                    recordedAt = it.recordedAt,
                )
            }
        return copy(
            checkIn = checkIn,
            supplementedGroups = supplementedGroups - TrackingSupplementGroup.FATIGUE,
            tracking =
                tracking.copy(
                    endedAt = endedAt,
                    elapsedMs = endedAt.toEpochMilli() - startedAt.toEpochMilli(),
                    movingMs = totalMovingMs,
                    maxContinuousMovingMs = null,
                    distanceMeters = distance,
                    averagePaceSecPerKm = if (distance > 0) totalMovingMs / distance else null,
                    routePoints = routePoints,
                    splits = emptyList(),
                    gapSplits = emptyList(),
                    cadenceSamples = cadenceSamples,
                    stepCount = null,
                    pauses = pauses,
                    heartRateSamples = heartRateSamples.takeIf { it.isNotEmpty() },
                    fatigueSignals = emptyList(),
                    voiceLogs = emptyList(),
                    intervals = intervalsOf(timeline),
                    segments = segments,
                    cadenceValid = cadenceSource != null,
                    intervalSummary = null,
                    fatigueEvaluation = null,
                ),
        )
    }

    private fun intervalsOf(timeline: Timeline): List<Interval>? =
        plannedSegments
            .mapIndexed { index, (kind, start, duration) ->
                Interval(
                    index = index,
                    kind = kind,
                    plannedMs = duration,
                    targetPace = null,
                    targetHeartRateMin = null,
                    targetHeartRateMax = null,
                    adjusted = false,
                    originalTargetPace = null,
                    startedAt = timeline.wall(start),
                    endedAt = timeline.wall(start + duration),
                    movingMs = duration,
                    averagePaceSecPerKm = null,
                    inRangeTimeRatio = null,
                    inHeartRateRangeRatio = null,
                    excluded = false,
                    excludedReason = null,
                )
            }.takeIf { it.isNotEmpty() }

    private fun phaseAt(movingMs: Long): FatiguePhase {
        var end = 0L
        phases.forEach { phase ->
            end += phase.durationMs
            if (movingMs < end) return phase
        }
        return phases.last()
    }

    private class Timeline(
        private val startedAt: Instant,
        private val gaps: List<FatigueGap>,
    ) {
        // 이동 시간 movingMs 지점의 실제 시각. 그 앞에 끼어든 비이동 구간 길이를 더한다.
        fun wall(movingMs: Long): Instant =
            startedAt.plusMillis(movingMs + gaps.filter { it.atMovingMs < movingMs }.sumOf { it.durationMs })

        fun gapStart(gap: FatigueGap): Instant = wall(gap.atMovingMs)
    }

    private companion object {
        const val MINUTE_MS = 60_000.0
        const val START_LAT = 37.5665
        const val START_LON = 126.9780

        // RecordFrameSource 거리(지구 반지름 6,371km)와 같은 위도 1도 길이.
        const val METERS_PER_DEGREE = 6_371_000.0 * Math.PI / 180
        const val FLAT_ALTITUDE_METERS = 30.0
    }
}

/**
 * 008 재생 시나리오(quickstart). seed·clock·시간대를 고정해 같은 입력이면 같은 기록이 나온다.
 * 이름 붙은 시나리오(CADENCE_DROP_15MIN 등)는 User Story phase에서 더한다.
 */
object FatigueScenarios {
    const val SEED = 8008L
    val CLOCK_AT: Instant = Instant.parse("2026-10-20T06:00:00Z")
    val ZONE: ZoneId = ZoneId.of("Asia/Seoul")
    val OWNER: Id = Id(UUID.fromString("00000000-0000-4000-8000-000000008008"))

    fun clock(): FixedClock = FixedClock(CLOCK_AT, ZONE)

    fun highHeartRate(): FatigueScenario =
        build("HIGH_HEART_RATE") {
            baseScenario = SampleScenario.HIGH_HEART_RATE
            birthYear = 1986
            phase(10.0, 360.0, 172.0, 140)
            phase(6.0, 360.0, 172.0, 165)
            phase(4.0, 360.0, 172.0, 140)
        }

    fun hrDrift(): FatigueScenario =
        build("HR_DRIFT") {
            phase(15.0, 360.0, 172.0, 140)
            phase(15.0, 360.0, 172.0, 154)
        }

    fun hrGap40s(): FatigueScenario {
        val base = highHeartRate()
        val from = base.run.startedAt.plusSeconds(11 * 60)
        return base.copy(
            name = "HR_GAP_40S",
            run =
                base.run.copy(
                    tracking =
                        base.run.tracking.copy(
                            heartRateSamples =
                                base.run.tracking.heartRateSamples.orEmpty().filter {
                                    !it.at.isAfter(from) || it.at.isAfter(from.plusSeconds(40))
                                },
                        ),
                ),
        )
    }

    fun noBirthYear(): FatigueScenario =
        highHeartRate().let {
            it.copy(name = "NO_BIRTH_YEAR", profile = it.profile.copy(birthYear = null))
        }

    fun hrBackfill(): FatigueScenario =
        hrDrift().let {
            it.copy(
                name = "HR_BACKFILL",
                run =
                    it.run.copy(
                        tracking =
                            it.run.tracking.copy(
                                heartRateSamples =
                                    it.run.tracking.heartRateSamples.orEmpty().mapIndexed { index, sample ->
                                        sample.copy(
                                            source =
                                                if (index % 2 ==
                                                    0
                                                ) {
                                                    HeartRateSource.WATCH_RETRY
                                                } else {
                                                    HeartRateSource.HEALTH_CONNECT
                                                },
                                        )
                                    },
                            ),
                    ),
            )
        }

    fun watchOnly(): FatigueScenario =
        highHeartRate().let {
            it.copy(name = "WATCH_ONLY", run = it.run.copy(mode = com.learnrun.core.domain.model.RunMode.WATCH))
        }

    fun build(
        name: String,
        block: FatigueRunBuilder.() -> Unit,
    ): FatigueScenario = FatigueRunBuilder().apply(block).build(name)

    /**
     * [run]보다 [hoursBefore]시간 앞에 끝난 기록. 민감 기준(직전 체감 강도·직전 스테이지 통과) 표본에 쓴다.
     * [kind]는 MAINTENANCE 또는 INTERVAL만 받는다.
     */
    fun earlierRun(
        run: RunRecord,
        id: Id,
        hoursBefore: Long,
        kind: RunKind = RunKind.MAINTENANCE,
        perceivedExertion: Int?,
        passed: Boolean?,
    ): RunRecord {
        require(kind == RunKind.MAINTENANCE || kind == RunKind.INTERVAL) { "kind는 MAINTENANCE·INTERVAL만" }
        val shift = Duration.ofHours(hoursBefore)
        val report = requireNotNull(run.report) { "기본 기록에 report가 있어야 한다" }
        val startedAt = run.startedAt.minus(shift)
        val localDate = RunCalendar.localDateOf(startedAt, run.start.zoneId)
        return run.copy(
            id = id,
            kind = kind,
            startedAt = startedAt,
            start = run.start.copy(runId = id, localDate = localDate, belongingWeek = RunCalendar.belongingWeekOf(localDate)),
            checkIn = run.checkIn?.copy(runId = id, recordedAt = run.checkIn!!.recordedAt.minus(shift)),
            tracking =
                run.tracking.copy(
                    endedAt = run.tracking.endedAt!!.minus(shift),
                    routePoints = emptyList(),
                    pauses = emptyList(),
                    segments = emptyList(),
                ),
            report =
                report.copy(
                    perceivedExertion = perceivedExertion,
                    passed = passed,
                    calories = report.calories?.copy(runId = id),
                    targetDistanceMeasurement = report.targetDistanceMeasurement?.copy(runId = id),
                    inRangeTimeRatio = if (kind == RunKind.INTERVAL) null else report.inRangeTimeRatio,
                ),
        )
    }

    /** 30분 동안 같은 페이스·케이던스로 달린 기록. 신호가 없어야 하는 기준 표본이다. */
    fun steady(): FatigueScenario =
        build("STEADY_30MIN") {
            phase(minutes = 30.0, paceSecPerKm = 360.0, cadenceSpm = 170.0)
        }

    // US1 표본(quickstart US1 표). 기준 페이스 360초/km, 케이던스 172spm. 저하는 페이스 +12%, 케이던스 -7%다.
    private const val BASE_PACE = 360.0
    private const val BASE_CADENCE = 172.0
    private const val SLOW_PACE = BASE_PACE * 1.12
    private const val LOW_CADENCE = 160.0

    /** 15분부터 3분 동안 케이던스 -7%, GAP 페이스 +12%. `FATIGUE` 1개, 이동 15:00, 원인 케이던스 하락·페이스 저하(US1-1). */
    fun cadenceDrop15Min(): FatigueScenario =
        build("CADENCE_DROP_15MIN") {
            baseScenario = SampleScenario.FATIGUE
            // 001 FATIGUE 체크인은 피로도가 높아 민감 기준이 켜진다. 이 표본은 평상시 체크인으로 본다.
            checkInPain = false
            checkInFatigue = 2
            phase(minutes = 15.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            phase(minutes = 3.0, paceSecPerKm = SLOW_PACE, cadenceSpm = LOW_CADENCE)
            phase(minutes = 12.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
        }

    /** 케이던스는 그대로, 22~25분에 1분 페이스가 오르내린다. 기준 변동 폭 10초(355~365)의 2.3배(23초). `FATIGUE` 1개, 원인 흔들림(US1-2). */
    fun paceUnstable(): FatigueScenario =
        build("PACE_UNSTABLE") {
            phase(minutes = 3.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            listOf(355.0, 365.0, 355.0, 365.0, 355.0).forEach { phase(minutes = 1.0, paceSecPerKm = it, cadenceSpm = BASE_CADENCE) }
            phase(minutes = 13.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            listOf(348.5, 371.5, 348.5).forEach { phase(minutes = 1.0, paceSecPerKm = it, cadenceSpm = BASE_CADENCE) }
            phase(minutes = 9.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
        }

    /** 12분에 30초 자동 일시정지. 신호 0개(US1-3). */
    fun autoPause30s(): FatigueScenario =
        build("AUTO_PAUSE_30S") {
            phase(minutes = 20.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            gap(atMinutes = 12.0, seconds = 30, kind = FatigueGapKind.AUTO_PAUSE)
        }

    /** 자동 일시정지 끔, 14분에 40초 멈춤(STOPPED_EXCLUDED). 신호 0개(FR-002). */
    fun stopped40s(): FatigueScenario =
        build("STOPPED_40S") {
            phase(minutes = 20.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            gap(atMinutes = 14.0, seconds = 40, kind = FatigueGapKind.STOPPED)
        }

    /** 시작 2분 동안 15초마다 페이스·케이던스가 크게 흔들린다. 신호 0개(US1-4). */
    fun earlySpike(): FatigueScenario =
        build("EARLY_SPIKE") {
            repeat(4) {
                phase(minutes = 0.25, paceSecPerKm = 240.0, cadenceSpm = 190.0)
                phase(minutes = 0.25, paceSecPerKm = 480.0, cadenceSpm = 140.0)
            }
            phase(minutes = 28.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
        }

    /** 18분에 10초 동안 페이스가 튄다(GPS 튐). 신호 0개(US1-5). */
    fun gpsSpike10s(): FatigueScenario =
        build("GPS_SPIKE_10S") {
            phase(minutes = 18.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            phase(minutes = 10.0 / 60, paceSecPerKm = 120.0, cadenceSpm = BASE_CADENCE)
            phase(minutes = 12.0 - 10.0 / 60, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
        }

    /** 체크인 피로도 4, 20분부터 1분 10초 케이던스 하락·페이스 저하. 민감 기준으로 `FATIGUE` 1개(US1-6). */
    fun sensitiveCheckIn(): FatigueScenario =
        build("SENSITIVE_CHECKIN") {
            checkInFatigue = 4
            phase(minutes = 20.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            phase(minutes = 70.0 / 60, paceSecPerKm = SLOW_PACE, cadenceSpm = LOW_CADENCE)
            phase(minutes = 10.0 - 70.0 / 60, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
        }

    /** 001 `NO_CADENCE`(동작 권한 거절) 기록에 15분부터 2분 페이스 저하. 원인은 페이스 저하만(US1-7). */
    fun noCadenceSlowdown(): FatigueScenario =
        build("NO_CADENCE_SLOWDOWN") {
            baseScenario = SampleScenario.NO_CADENCE
            cadenceSource = null
            phase(minutes = 15.0, paceSecPerKm = BASE_PACE)
            phase(minutes = 2.0, paceSecPerKm = SLOW_PACE)
            phase(minutes = 13.0, paceSecPerKm = BASE_PACE)
        }

    /** 고도 없음(GAP 없음), 15분부터 [slowMinutes]분 저하. 지속 4분이 필요해 3분이면 0개, 5분이면 1개(Edge). */
    fun noElevation(slowMinutes: Double = 3.0): FatigueScenario =
        build("NO_ELEVATION") {
            altitude = false
            phase(minutes = 15.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
            phase(minutes = slowMinutes, paceSecPerKm = SLOW_PACE, cadenceSpm = LOW_CADENCE)
            phase(minutes = 15.0 - slowMinutes, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
        }

    /** 이동 9분 기록. `evaluated=false`, `TOO_SHORT`(FR-004). */
    fun short9Min(): FatigueScenario =
        build("SHORT_9MIN") {
            phase(minutes = 9.0, paceSecPerKm = BASE_PACE, cadenceSpm = BASE_CADENCE)
        }

    /**
     * 구간이 긴 인터벌(FAST 4분 300초/km, RECOVERY 4분 420초/km 세 번). [slowLastRecovery]면 마지막 회복 구간만
     * 페이스 +12%·케이던스 -6%로 지친다. 종류가 다른 구간끼리는 비교하지 않는다(FR-011).
     */
    fun longInterval(slowLastRecovery: Boolean = false): FatigueScenario =
        build("LONG_INTERVAL") {
            baseScenario = SampleScenario.INTERVAL
            runKind = RunKind.INTERVAL
            // 001 INTERVAL은 휴대폰+워치 기록이라 케이던스 출처가 WATCH다.
            cadenceSource = CadenceSource.WATCH
            segment(IntervalKind.WARMUP, minutes = 5.0, paceSecPerKm = 400.0, cadenceSpm = 165.0)
            repeat(3) { round ->
                segment(IntervalKind.FAST, minutes = 4.0, paceSecPerKm = 300.0, cadenceSpm = 180.0)
                val tired = slowLastRecovery && round == 2
                segment(
                    IntervalKind.RECOVERY,
                    minutes = 4.0,
                    paceSecPerKm = if (tired) 470.0 else 420.0,
                    cadenceSpm = if (tired) 150.0 else 160.0,
                )
            }
            segment(IntervalKind.COOLDOWN, minutes = 5.0, paceSecPerKm = 420.0, cadenceSpm = 160.0)
        }

    /**
     * FAST 3분·RECOVERY 3분을 네 번 반복하고 뒤 두 번의 FAST만 지친 인터벌. 3분 구간은 전환 앞뒤 15초를 빼면 판정 창이 1개뿐이라
     * 구간 하나 안에서 지속 2분을 채울 수 없다. 떨어진 FAST 구간을 이어 붙이지 않으면 신호가 없다.
     */
    fun shortRepInterval(): FatigueScenario =
        build("SHORT_REP_INTERVAL") {
            baseScenario = SampleScenario.INTERVAL
            runKind = RunKind.INTERVAL
            cadenceSource = CadenceSource.WATCH
            segment(IntervalKind.WARMUP, minutes = 5.0, paceSecPerKm = 400.0, cadenceSpm = 165.0)
            repeat(4) { round ->
                val tired = round >= 2
                segment(
                    IntervalKind.FAST,
                    minutes = 3.0,
                    paceSecPerKm = if (tired) 340.0 else 300.0,
                    cadenceSpm = if (tired) 165.0 else 180.0,
                )
                segment(IntervalKind.RECOVERY, minutes = 3.0, paceSecPerKm = 420.0, cadenceSpm = 160.0)
            }
            segment(IntervalKind.COOLDOWN, minutes = 5.0, paceSecPerKm = 420.0, cadenceSpm = 160.0)
        }
}
