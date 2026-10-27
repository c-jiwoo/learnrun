package com.learnrun.core.simulator.course

import com.learnrun.core.domain.tracking.Geo
import com.learnrun.core.simulator.scenario.CoursePoint
import com.learnrun.core.simulator.scenario.CourseSection
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.VirtualCourse

/**
 * 누적 이동 거리 → 코스 위의 실제 위치·고도·구간(data-model 3절). GPS 오차·끊김과 무관한 실제 위치다.
 * 반복 코스는 한 바퀴 끝에서 다음 바퀴 시작으로 이어지고, 마지막 바퀴 끝에 닿으면 [CoursePosition.finished]가 true다(러너는 STOP).
 */
class CourseTrack(
    val course: VirtualCourse,
) {
    private val points = course.points
    private val cumulative: DoubleArray =
        DoubleArray(points.size).also { acc ->
            for (i in 1 until points.size) {
                acc[i] = acc[i - 1] + Geo.distanceMeters(points[i - 1].lat, points[i - 1].lon, points[i].lat, points[i].lon)
            }
        }

    /** 한 바퀴 거리. parser가 계산한 값과 같은 식이다. */
    val lapMeters: Double = cumulative.last()

    val totalMeters: Double = lapMeters * course.repeatCount

    init {
        check(lapMeters == ScenarioParser.lapDistanceMeters(points)) { "코스 거리 계산이 parser와 다르다" }
    }

    fun positionAt(distanceMeters: Double): CoursePosition {
        require(distanceMeters >= 0.0) { "이동 거리는 음수일 수 없다" }
        if (distanceMeters >= totalMeters) return position(course.repeatCount - 1, lapMeters, finished = true)
        val lap = (distanceMeters / lapMeters).toInt().coerceAtMost(course.repeatCount - 1)
        return position(lap, distanceMeters - lap * lapMeters, finished = false)
    }

    /**
     * 한 바퀴 거리 기준 구간. 구간은 [fromMeters, toMeters)이고, 한 바퀴 끝점은 그 점에서 끝나는 구간에 넣는다.
     * 설정이 없는 곳은 null(경로 고도·무풍·오차 0·정상 GPS)이다.
     */
    fun sectionAt(lapDistanceMeters: Double): CourseSection? =
        course.sections.firstOrNull { lapDistanceMeters >= it.fromMeters && lapDistanceMeters < it.toMeters }
            ?: course.sections.firstOrNull { lapDistanceMeters >= lapMeters && it.toMeters >= lapMeters }

    private fun position(
        lap: Int,
        lapDistance: Double,
        finished: Boolean,
    ): CoursePosition {
        val index = segmentIndex(lapDistance)
        val a = points[index]
        val b = points[index + 1]
        val length = cumulative[index + 1] - cumulative[index]
        val fraction = if (length == 0.0) 0.0 else ((lapDistance - cumulative[index]) / length).coerceIn(0.0, 1.0)
        val section = sectionAt(lapDistance)
        val altitude =
            if (section != null) {
                val span = section.toMeters - section.fromMeters
                section.fromAltitudeMeters +
                    (section.toAltitudeMeters - section.fromAltitudeMeters) * ((lapDistance - section.fromMeters) / span).coerceIn(0.0, 1.0)
            } else {
                lerp(a.altitudeMeters, b.altitudeMeters, fraction)
            }
        return CoursePosition(
            lat = lerp(a.lat, b.lat, fraction),
            lon = lerp(a.lon, b.lon, fraction),
            altitudeMeters = altitude,
            lap = lap,
            lapDistanceMeters = lapDistance,
            bearingDegrees = Geo.bearingDegrees(a.lat, a.lon, b.lat, b.lon),
            section = section,
            finished = finished,
        )
    }

    /** lapDistance가 들어가는 점 사이 구간의 시작 index. 끝점은 마지막 구간에 넣는다. */
    private fun segmentIndex(lapDistance: Double): Int {
        var low = 0
        var high = points.size - 2
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (cumulative[mid] <= lapDistance) low = mid else high = mid - 1
        }
        // 길이 0인 구간(같은 점이 이어짐)은 건너뛴다.
        while (low < points.size - 2 && cumulative[low + 1] == cumulative[low]) low++
        return low
    }

    private fun lerp(
        from: Double,
        to: Double,
        fraction: Double,
    ) = from + (to - from) * fraction
}

data class CoursePosition(
    val lat: Double,
    val lon: Double,
    val altitudeMeters: Double,
    /** 0부터 센 바퀴 번호. */
    val lap: Int,
    val lapDistanceMeters: Double,
    /** 지금 지나는 점 사이 방향. 북 0 시계방향 [0, 360). */
    val bearingDegrees: Double,
    val section: CourseSection?,
    /** 마지막 바퀴 끝에 닿았다. 러너는 STOP이고 달리기 종료는 저장된 종료 명령이 한다. */
    val finished: Boolean,
)

/** 실제 위치에 동·북 방향 오차(m)를 더한 위경도. GPS 오차 위치는 실제 위치와 따로 둔다. */
fun CoursePosition.offsetBy(
    eastMeters: Double,
    northMeters: Double,
): Pair<Double, Double> {
    val metersPerDegreeLat = 111_320.0
    val metersPerDegreeLon = metersPerDegreeLat * kotlin.math.cos(Math.toRadians(lat))
    return (lat + northMeters / metersPerDegreeLat) to (lon + eastMeters / metersPerDegreeLon)
}
