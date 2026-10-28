package com.learnrun.core.domain.model.run

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.enumCode
import com.learnrun.core.domain.common.validated
import java.time.Instant

data class RoutePoint(
    val seq: Int,
    val at: Instant,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Double,
) {
    fun validate(): DomainResult<RoutePoint> =
        validated {
            atLeast(seq, 0, "seq")
            number(latitude, "latitude", range = -90.0..90.0)
            number(longitude, "longitude", range = -180.0..180.0)
            number(altitudeMeters, "altitudeMeters")
            number(accuracyMeters, "accuracyMeters", min = 0.0)
        }
}

/** 1km 구간과 마지막 잔여 구간. */
data class Split(
    val index: Int,
    val distanceMeters: Double,
    val movingMs: Long,
    val paceSecPerKm: Double?,
) {
    fun validate(): DomainResult<Split> =
        validated {
            atLeast(index, 0, "index")
            number(distanceMeters, "distanceMeters", min = 0.0)
            atLeast(movingMs, 0, "movingMs")
            number(paceSecPerKm, "paceSecPerKm", exclusiveMin = 0.0)
        }
}

enum class CadenceSource {
    PHONE,
    WATCH,
}

data class CadenceSample(
    val seq: Int,
    val at: Instant,
    val spm: Double,
    val source: CadenceSource,
) {
    fun validate(): DomainResult<CadenceSample> =
        validated {
            atLeast(seq, 0, "seq")
            number(spm, "spm", min = 0.0)
        }
}

enum class HeartRateSource {
    WATCH_LIVE,
    WATCH_RETRY,
    HEALTH_CONNECT,
}

data class HeartRateSample(
    val seq: Int,
    val at: Instant,
    val bpm: Int,
    val trusted: Boolean,
    val source: HeartRateSource,
) {
    fun validate(): DomainResult<HeartRateSample> =
        validated {
            atLeast(seq, 0, "seq")
            atLeast(bpm, 1, "bpm")
        }
}

enum class PauseKind {
    AUTO,
    MANUAL,
}

/** 일시정지. 멈춤·맞바람·앱 공백은 여기가 아니라 [TrackSegment]에 둔다. */
data class Pause(
    val startedAt: Instant,
    val endedAt: Instant?,
    val kind: PauseKind,
)

data class WeatherHour(
    val at: Instant,
    val windSpeedMps: Double,
    val windDirectionDegrees: Double,
) {
    fun validate(): DomainResult<WeatherHour> =
        validated {
            number(windSpeedMps, "windSpeedMps", min = 0.0)
            number(windDirectionDegrees, "windDirectionDegrees", min = 0.0, exclusiveMax = 360.0)
        }
}

enum class TrackSegmentKind {
    SIGNAL_LOST,
    STOPPED_EXCLUDED,
    HEADWIND,
    APP_GAP,
}

/** 1.1.0 추적 구간(data-model 17절). 006만 쓰고 008·009는 읽기만 한다. APP_GAP은 이동 시간·거리에 넣지 않는다. */
data class TrackSegment(
    val seq: Int,
    val kind: TrackSegmentKind,
    val startedAt: Instant,
    val endedAt: Instant?,
    val headingDegrees: Double?,
    val headwindMps: Double?,
    val announced: Boolean,
) {
    fun validate(): DomainResult<TrackSegment> =
        validated {
            atLeast(seq, 0, "seq")
            notBefore(startedAt, endedAt, "endedAt")
            if (kind == TrackSegmentKind.HEADWIND) {
                number(headingDegrees, "headingDegrees", min = 0.0, exclusiveMax = 360.0)
                number(headwindMps, "headwindMps", min = 0.0)
            } else {
                absent(headingDegrees, "headingDegrees")
                absent(headwindMps, "headwindMps")
            }
        }
}

/** 006 추적 종료 사유. 1.1.0에서 목록을 고정했고 1.2.0에서 일시정지 방치 자동 종료([PAUSE_TIMEOUT], 006 FR-032)를 더했다. */
enum class TrackingEndReason {
    USER,
    GOAL,
    SAFETY_LIMIT,
    STOP,
    APP_EXIT,
    PERMISSION_REVOKED,
    LOCATION_OFF,
    START_FAILED,
    PAUSE_TIMEOUT,
    ;

    companion object {
        fun parse(code: String): DomainResult<TrackingEndReason> = enumCode(code, "trackingEndReason")
    }
}

/**
 * tracking 영역의 현재 snapshot(openapi Tracking, data-model 5·17절). 기록 장치(006·013)가 쓴다.
 * endedAt 뒤에는 보충 묶음 두 개([TrackingSupplementGroup])만 바꿀 수 있다.
 */
data class Tracking(
    val endedAt: Instant?,
    val elapsedMs: Long,
    val movingMs: Long,
    val maxContinuousMovingMs: Long?,
    val durationGoalAchieved: Boolean?,
    val distanceMeters: Double,
    val averagePaceSecPerKm: Double?,
    val routePoints: List<RoutePoint>,
    val splits: List<Split>,
    val gapSplits: List<Split>,
    val cadenceSamples: List<CadenceSample>,
    val stepCount: Long?,
    val pauses: List<Pause>,
    val weather: List<WeatherHour>,
    // 워치를 차지 않았으면 null. 관측 중 결측은 빈 구간이다.
    val heartRateSamples: List<HeartRateSample>?,
    val fatigueSignals: List<FatigueSignal>,
    val voiceLogs: List<VoiceLog>,
    val intervals: List<Interval>?,
    val trackingEndReason: TrackingEndReason?,
    // 이하 1.1.0. 1.0.0 payload에는 없어 null·빈 목록으로 읽는다.
    val segments: List<TrackSegment>,
    val completed: Boolean?,
    val goalCompletedAt: Instant?,
    val cadenceValid: Boolean?,
    val trackingRuleVersion: String?,
    val intervalSummary: IntervalSummary?,
    val fatigueEvaluation: FatigueEvaluation?,
) {
    val inProgress: Boolean get() = endedAt == null

    fun validate(): DomainResult<Tracking> =
        validated {
            atLeast(elapsedMs, 0, "elapsedMs")
            atLeast(movingMs, 0, "movingMs")
            check(movingMs <= elapsedMs, "movingMs", ValidationCodes.OUT_OF_RANGE)
            atLeast(maxContinuousMovingMs, 0, "maxContinuousMovingMs")
            maxContinuousMovingMs?.let { check(it <= movingMs, "maxContinuousMovingMs", ValidationCodes.OUT_OF_RANGE) }
            number(distanceMeters, "distanceMeters", min = 0.0)
            number(averagePaceSecPerKm, "averagePaceSecPerKm", exclusiveMin = 0.0)
            atLeast(stepCount, 0, "stepCount")
            if (inProgress) absent(trackingEndReason, "trackingEndReason")

            nestedEach("routePoints", routePoints) { it.validate() }
            sequence("routePoints", routePoints.map { it.seq to it.at })
            nestedEach("splits", splits) { it.validate() }
            unique(splits.map { it.index }, "splits")
            nestedEach("gapSplits", gapSplits) { it.validate() }
            unique(gapSplits.map { it.index }, "gapSplits")
            nestedEach("cadenceSamples", cadenceSamples) { it.validate() }
            sequence("cadenceSamples", cadenceSamples.map { it.seq to it.at })
            pauses.forEachIndexed { index, pause ->
                notBefore(pause.startedAt, pause.endedAt, "pauses[$index].endedAt")
                // 종료 기록의 열린 pause는 endedAt으로 닫는다.
                if (!inProgress) required(pause.endedAt, "pauses[$index].endedAt")
            }
            nestedEach("weather", weather) { it.validate() }
            heartRateSamples?.let { samples ->
                nestedEach("heartRateSamples", samples) { it.validate() }
                sequence("heartRateSamples", samples.map { it.seq to it.at })
            }
            nestedEach("fatigueSignals", fatigueSignals) { it.validate() }
            unique(fatigueSignals.map { it.id }, "fatigueSignals")
            intervals?.let { list ->
                nestedEach("intervals", list) { it.validate() }
                unique(list.map { it.index }, "intervals")
            }

            nestedEach("segments", segments) { it.validate() }
            sequence("segments", segments.map { it.seq to it.startedAt })
            segments.forEachIndexed { index, segment ->
                if (!inProgress) required(segment.endedAt, "segments[$index].endedAt")
            }
            segments.groupBy { it.kind }.values.forEach { sameKind ->
                sameKind.sortedBy { it.startedAt }.zipWithNext().forEach { (prev, next) ->
                    val prevEnd = prev.endedAt
                    check(prevEnd != null && !next.startedAt.isBefore(prevEnd), "segments", ValidationCodes.OVERLAP)
                }
            }
            intervalSummary?.let { nested("intervalSummary", it.validate()) }
            fatigueEvaluation?.let { nested("fatigueEvaluation", it.validate()) }
        }

    companion object {
        /** 출발 직후 빈 tracking. */
        fun empty(): Tracking =
            Tracking(
                endedAt = null,
                elapsedMs = 0,
                movingMs = 0,
                maxContinuousMovingMs = null,
                durationGoalAchieved = null,
                distanceMeters = 0.0,
                averagePaceSecPerKm = null,
                routePoints = emptyList(),
                splits = emptyList(),
                gapSplits = emptyList(),
                cadenceSamples = emptyList(),
                stepCount = null,
                pauses = emptyList(),
                weather = emptyList(),
                heartRateSamples = null,
                fatigueSignals = emptyList(),
                voiceLogs = emptyList(),
                intervals = null,
                trackingEndReason = null,
                segments = emptyList(),
                completed = null,
                goalCompletedAt = null,
                cadenceValid = null,
                trackingRuleVersion = null,
                intervalSummary = null,
                fatigueEvaluation = null,
            )
    }
}

/** seq는 겹치지 않고, seq 순으로 놓았을 때 시각이 거꾸로 가지 않는다. */
private fun com.learnrun.core.domain.common.Checks.sequence(
    field: String,
    items: List<Pair<Int, Instant>>,
) {
    unique(items.map { it.first }, field)
    items.sortedBy { it.first }.zipWithNext().forEach { (prev, next) ->
        check(!next.second.isBefore(prev.second), field, ValidationCodes.ORDER)
    }
}
