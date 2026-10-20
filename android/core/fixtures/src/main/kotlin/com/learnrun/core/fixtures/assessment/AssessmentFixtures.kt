package com.learnrun.core.fixtures.assessment

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserId
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import java.time.Instant
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * 003 측정 golden 표본. 같은 seed·clock·owner면 같은 run을 만든다(FR-010, SC-002).
 * 006 추적 없이 경로 점·멈춤·앱 종료 공백·정확도·자동 일시정지를 지정한 측정 run을 만든다.
 * 수치는 표본 값이고 006·009 계산 규칙이 아니다.
 */
object AssessmentFixtures {
    // 위치 표본 간격. 이동 구간 안에서 이 간격으로 점을 남긴다.
    const val POINT_INTERVAL_MS = 5_000L

    /** [spec]대로 종료된 측정 run 하나. 시작 시각은 [clock] 기준 7일 전 07:00(현지)이다. */
    fun run(
        spec: AssessmentRunSpec,
        seed: Long,
        clock: Clock,
        owner: UserId,
    ): RunRecord {
        val ids = SeededIdGenerator(seed)
        val random = Random(seed)
        val runId = ids.newId()
        val zone = clock.zoneId()
        val startedAt =
            RunCalendar
                .localDateOf(clock.now(), zone)
                .minusDays(7)
                .atTime(7, 0)
                .atZone(zone)
                .toInstant()
        val timeline = Timeline.build(spec, startedAt, random)
        val placement = RunCalendar.placementOf(startedAt, zone)
        val start =
            RunStartSnapshot(
                runId = runId,
                axis = spec.axis,
                targetDistanceMeters = spec.targetDistanceMeters,
                ladderId = null,
                currentStageNumber = null,
                selectedStageNumber = null,
                challengeStageNumber = null,
                challengeGoal = null,
                targetPace = null,
                zoneId = zone,
                localDate = placement.localDate,
                belongingWeek = placement.belongingWeek,
                weightKg = RunStartSnapshot.DEFAULT_WEIGHT_KG,
                weightSource = WeightSource.DEFAULT,
                aiConsentId = null,
                trainingConsentId = null,
                autoPause = spec.autoPause,
            )
        return RunRecord(
            id = runId,
            userId = owner,
            kind = RunKind.ASSESSMENT,
            goalSnapshot =
                GoalSnapshot(
                    kind = GoalSnapshotKind.ASSESSMENT,
                    goal = spec.goal,
                    ladderId = null,
                    stageNumber = null,
                    assessmentConfiguration = spec.configuration,
                    safetyLimitMs = spec.safetyLimitMs,
                ),
            mode = RunMode.PHONE,
            startedAt = startedAt,
            start = start,
            phonePosition = PhonePosition.POCKET,
            checkIn = null,
            tracking = timeline.tracking(spec.endReason),
            report = null,
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }
}

/** 측정 run 표본 입력. [legs]를 순서대로 이어 붙인 것이 출발부터 종료까지의 시간 축이다. */
data class AssessmentRunSpec(
    val legs: List<Leg>,
    val axis: Axis = Axis.DURATION,
    val goal: Goal? = null,
    val targetDistanceMeters: Double? = null,
    val configuration: AssessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
    val safetyLimitMs: Long = 90L * 60_000,
    // 켜짐이면 멈춤을 Pause(AUTO)로, 꺼짐이면 STOPPED_EXCLUDED 구간으로 남긴다(006 data-model).
    val autoPause: Boolean = false,
    val endReason: TrackingEndReason = TrackingEndReason.USER,
)

/** 시간 축의 한 조각. */
sealed interface Leg {
    val durationMs: Long

    /** 일정한 페이스로 이동. [accuracyMeters]는 이 구간 위치 점의 정확도다. [signalLost]면 점을 남기지 않고 SIGNAL_LOST 구간이 된다. */
    data class Move(
        override val durationMs: Long,
        val paceSecPerKm: Double,
        val accuracyMeters: Double = 5.0,
        val signalLost: Boolean = false,
    ) : Leg

    /** 멈춰 섬. 걷기는 [Move]로 둔다. */
    data class Stop(
        override val durationMs: Long,
    ) : Leg

    /** 앱이 꺼져 기록이 끊긴 공백(APP_GAP). 이동 시간·거리에 넣지 않는다. */
    data class AppGap(
        override val durationMs: Long,
    ) : Leg
}

/** [AssessmentRunSpec]을 시각·거리·점으로 펼친 결과. */
private class Timeline(
    private val spec: AssessmentRunSpec,
    private val startedAt: Instant,
    private val points: List<RoutePoint>,
    private val stops: List<Pair<Instant, Instant>>,
    private val gaps: List<Pair<Instant, Instant>>,
    private val signalLost: List<Pair<Instant, Instant>>,
    private val distanceMeters: Double,
) {
    private val elapsedMs = spec.legs.sumOf { it.durationMs }
    private val endedAt: Instant = startedAt.plusMillis(elapsedMs)

    fun tracking(endReason: TrackingEndReason): Tracking {
        val stopMs = spec.legs.filterIsInstance<Leg.Stop>().sumOf { it.durationMs }
        val gapMs = spec.legs.filterIsInstance<Leg.AppGap>().sumOf { it.durationMs }
        // 006 기준: 앱 공백은 이동 시간에서 빼고, 멈춤은 자동 일시정지가 켜졌을 때만 뺀다.
        val movingMs = elapsedMs - gapMs - if (spec.autoPause) stopMs else 0
        val pauses = if (spec.autoPause) stops.map { (from, to) -> Pause(from, to, PauseKind.AUTO) } else emptyList()
        val segmentRanges =
            buildList {
                if (!spec.autoPause) stops.forEach { add(TrackSegmentKind.STOPPED_EXCLUDED to it) }
                gaps.forEach { add(TrackSegmentKind.APP_GAP to it) }
                signalLost.forEach { add(TrackSegmentKind.SIGNAL_LOST to it) }
            }.sortedWith(compareBy({ it.second.first }, { it.first.ordinal }))
        val segments =
            segmentRanges.mapIndexed { seq, (kind, range) ->
                TrackSegment(seq, kind, range.first, range.second, headingDegrees = null, headwindMps = null, announced = false)
            }
        return Tracking.empty().copy(
            endedAt = endedAt,
            elapsedMs = elapsedMs,
            movingMs = movingMs,
            distanceMeters = distanceMeters,
            averagePaceSecPerKm = if (distanceMeters > 0) Math.round(movingMs / distanceMeters * 10) / 10.0 else null,
            routePoints = points,
            pauses = pauses,
            trackingEndReason = endReason,
            segments = segments,
            trackingRuleVersion = "fixture-tracking-1",
        )
    }

    companion object {
        fun build(
            spec: AssessmentRunSpec,
            startedAt: Instant,
            random: Random,
        ): Timeline {
            val points = mutableListOf<RoutePoint>()
            val stops = mutableListOf<Pair<Instant, Instant>>()
            val gaps = mutableListOf<Pair<Instant, Instant>>()
            val lost = mutableListOf<Pair<Instant, Instant>>()
            // 경도는 seed마다 조금 다르게 두어 표본을 구분한다. 거리는 위도 방향 이동으로만 만든다.
            val lon = AssessmentFixturesGeo.round6(126.978 + random.nextInt(0, 1000) * 1e-6)
            var at = 0L
            var distance = 0.0

            fun point(
                atMs: Long,
                meters: Double,
                accuracy: Double,
            ) {
                val instant = startedAt.plusMillis(atMs)
                if (points.lastOrNull()?.at == instant) return
                points +=
                    RoutePoint(
                        seq = points.size,
                        at = instant,
                        latitude =
                            AssessmentFixturesGeo.round6(
                                AssessmentFixturesGeo.START_LAT + meters / AssessmentFixturesGeo.METERS_PER_DEGREE,
                            ),
                        longitude = lon,
                        altitudeMeters = 30.0,
                        accuracyMeters = accuracy,
                    )
            }

            spec.legs.forEach { leg ->
                val from = startedAt.plusMillis(at)
                val to = startedAt.plusMillis(at + leg.durationMs)
                when (leg) {
                    is Leg.Move -> {
                        val metersPerMs = 1.0 / leg.paceSecPerKm
                        if (leg.signalLost) {
                            lost += from to to
                        } else {
                            var t = 0L
                            while (t <= leg.durationMs) {
                                point(at + t, distance + t * metersPerMs, leg.accuracyMeters)
                                t += AssessmentFixtures.POINT_INTERVAL_MS
                            }
                            point(at + leg.durationMs, distance + leg.durationMs * metersPerMs, leg.accuracyMeters)
                        }
                        distance += leg.durationMs * metersPerMs
                    }

                    is Leg.Stop -> {
                        stops += from to to
                    }

                    is Leg.AppGap -> {
                        gaps += from to to
                    }
                }
                at += leg.durationMs
            }
            val roundedDistance = (distance * 10).roundToLong() / 10.0
            return Timeline(spec, startedAt, points, stops, gaps, lost, roundedDistance)
        }
    }
}

internal object AssessmentFixturesGeo {
    const val START_LAT = 37.5665
    const val METERS_PER_DEGREE = 111_320.0

    fun round6(value: Double): Double = Math.round(value * 1_000_000) / 1_000_000.0
}
