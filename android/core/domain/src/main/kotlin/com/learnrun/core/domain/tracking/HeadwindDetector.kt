package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.run.WeatherHour
import java.time.Duration
import java.time.Instant
import kotlin.math.cos

/**
 * 맞바람 구간(FR-033~036, research 15절, T077). 거리에 쓴 점을 100m씩 묶어 시작점→끝점 방위를 진행 방향으로 보고,
 * 그 시각 직전 시간대 날씨의 풍향(바람이 불어오는 방향)과 비교해 맞바람 성분 ws·cos(풍향 − 진행 방향)이 5m/s 이상이면 맞바람이다.
 * 같은 안내는 3분 안에 반복하지 않고, 맞바람이 3분 넘게 이어지면 3분 뒤 한 번 더 알린다. 날씨가 비어 있으면 계산하지 않는다.
 * 판정 범위·목표 페이스는 바꾸지 않는다(FR-035).
 */
class HeadwindDetector(
    weather: List<WeatherHour>,
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    data class Point(
        val at: Instant,
        val latitude: Double,
        val longitude: Double,
        val distanceMeters: Double,
    )

    sealed interface Event {
        data class Entered(
            val startedAt: Instant,
            val headingDegrees: Double,
            val headwindMps: Double,
            val announce: Boolean,
        ) : Event

        /** 맞바람이 이어지는 동안 3분이 지나 다시 알린다. */
        data class Announce(
            val at: Instant,
        ) : Event

        data class Left(
            val at: Instant,
        ) : Event
    }

    private var hours = weather.sortedBy { it.at }
    private var segmentStart: Point? = null
    private var last: Point? = null
    private var inHeadwind = false
    private var lastAnnouncedAt: Instant? = null

    val enabled: Boolean get() = hours.isNotEmpty()

    /**
     * 달리는 중 바람 입력을 바꾼다(015 시뮬레이터의 코스 구간 바람). 지금 묶고 있는 구간을 포함해 이후 판정부터 새 값을 쓴다.
     * 판정식·100m 묶음·3분 반복 규칙은 바꾸지 않는다.
     */
    fun replaceWeather(weather: List<WeatherHour>) {
        hours = weather.sortedBy { it.at }
    }

    /** 거리에 쓴 점을 넣는다. 100m가 차면 그 구간을 판정한다. */
    fun add(point: Point): List<Event> {
        if (!enabled) return emptyList()
        last = point
        val start = segmentStart ?: return emptyList<Event>().also { segmentStart = point }
        if (point.distanceMeters - start.distanceMeters < config.headwindSegmentMeters) return repeatIfDue(point.at)
        segmentStart = point
        return judge(start, point)
    }

    /** 끝날 때 마지막 50m 이상 잔여 구간도 판정한다. */
    fun finish(): List<Event> {
        val start = segmentStart ?: return emptyList()
        val end = last ?: return emptyList()
        if (end.distanceMeters - start.distanceMeters < config.headwindMinRemainderMeters) return emptyList()
        segmentStart = end
        return judge(start, end)
    }

    /**
     * 신호가 끊기거나 앱이 꺼졌다 이어 가면 지금 묶음을 버리고 새로 묶는다. 맞바람 상태도 끝내 다음 맞바람은 새 구간으로 들어간다.
     * 열린 HEADWIND 구간은 엔진이 끊긴 시각에 닫는다. 3분 반복 금지는 [lastAnnouncedAt]으로 이어진다.
     */
    fun reset() {
        segmentStart = null
        last = null
        inHeadwind = false
    }

    private fun judge(
        start: Point,
        end: Point,
    ): List<Event> {
        val heading = Geo.bearingDegrees(start.latitude, start.longitude, end.latitude, end.longitude)
        val hour = hours.lastOrNull { !it.at.isAfter(end.at) } ?: hours.first()
        val component = hour.windSpeedMps * cos(Math.toRadians(hour.windDirectionDegrees - heading))
        val headwind = component >= config.headwindMps
        return when {
            headwind && !inHeadwind -> {
                inHeadwind = true
                // 판정·안내는 묶음이 끝나는 end.at에 나가므로 3분 기준도 end.at이다(FR-034). 구간 시작은 start.at.
                val announce = due(end.at)
                if (announce) lastAnnouncedAt = end.at
                listOf(Event.Entered(start.at, heading, component, announce))
            }

            headwind -> {
                repeatIfDue(end.at)
            }

            inHeadwind -> {
                inHeadwind = false
                listOf(Event.Left(start.at))
            }

            else -> {
                emptyList()
            }
        }
    }

    private fun repeatIfDue(at: Instant): List<Event> {
        if (!inHeadwind || !due(at)) return emptyList()
        lastAnnouncedAt = at
        return listOf(Event.Announce(at))
    }

    private fun due(at: Instant): Boolean = lastAnnouncedAt?.let { Duration.between(it, at).toMillis() >= config.headwindRepeatMs } ?: true
}
