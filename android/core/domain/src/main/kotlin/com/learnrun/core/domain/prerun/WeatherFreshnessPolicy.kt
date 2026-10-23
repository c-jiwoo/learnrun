package com.learnrun.core.domain.prerun

import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.model.CachedWind
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.tracking.Geo
import com.learnrun.core.domain.weather.WindRules
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * 바람 예보 재사용 규칙(FR-027, FR-028, research 4절). 받은 지 1시간 안이고 질의 위치에서 10km 안이면 다시 묻지 않는다.
 * 다시 받지 못하면 1시간 안 값만 보여 주고, 넘었으면 비운다.
 */
object WeatherFreshnessPolicy {
    private val VALID = Duration.ofMillis(PreRunConfig.WEATHER_CACHE_VALID_MS)

    fun canReuse(
        cache: CachedWind,
        now: Instant,
        latitude: Double,
        longitude: Double,
    ): Boolean =
        isFresh(cache, now) &&
            Geo.distanceMeters(cache.queryLatitude, cache.queryLongitude, latitude, longitude) <
            PreRunConfig.WEATHER_REFRESH_DISTANCE_M

    fun onRefreshFailed(
        cache: CachedWind?,
        now: Instant,
    ): WindForecast = if (cache != null && isFresh(cache, now)) forecast(cache.hours, now) else WindForecast.Unavailable

    /** 지금 시각이 속한 정시부터 [PreRunConfig.WEATHER_FORECAST_HOURS]개를 보여 준다. 캐시를 다시 쓰면 지난 정시가 섞일 수 있다. */
    fun forecast(
        hours: List<WeatherHour>,
        now: Instant,
    ): WindForecast.Loaded {
        val start = now.truncatedTo(ChronoUnit.HOURS)
        val shown =
            hours
                .filter { !it.at.isBefore(start) }
                .sortedBy { it.at }
                .take(PreRunConfig.WEATHER_FORECAST_HOURS)
        return WindForecast.Loaded(shown, WindRules.isStrong(shown))
    }

    /** 서버에 보내는 좌표. 약 1km 단위라 10km 재요청 기준과 부딪히지 않는다. */
    fun roundCoordinate(value: Double): Double = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    private fun isFresh(
        cache: CachedWind,
        now: Instant,
    ): Boolean = Duration.between(cache.fetchedAt, now) <= VALID
}
