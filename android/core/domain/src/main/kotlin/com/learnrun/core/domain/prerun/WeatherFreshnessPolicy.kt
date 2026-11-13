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
 * 다시 받지 못하면 지금 위치에서도 다시 쓸 수 있는 값(1시간 안·10km 안)만 보관본 표시(`stale`)로 보여 주고, 아니면 비운다(019 FR-024).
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

    /** 위치를 알기 전에 먼저 보여 줄 값. 1시간 안에 받은 값만 쓴다(오프라인 재진입, US4-5). 인터넷이 없으면([offline]) 보관본 표시를 붙인다. */
    fun cached(
        cache: CachedWind?,
        now: Instant,
        offline: Boolean = false,
    ): WindForecast.Loaded? =
        cache?.takeIf { isFresh(it, now) }?.let { forecast(it.hours, now, it.fetchedAt, stale = offline, offline = offline) }

    /**
     * 다시 받지 못했을 때. 10km 넘게 떨어진 곳의 예보를 지금 위치 날씨처럼 보여 주지 않는다.
     * 쓸 보관본이 없으면 인터넷이 없을 때([offline]) [WindForecast.Offline], 그 밖의 실패는 [WindForecast.Unavailable]이다.
     */
    fun onRefreshFailed(
        cache: CachedWind?,
        now: Instant,
        latitude: Double,
        longitude: Double,
        offline: Boolean = false,
    ): WindForecast =
        when {
            cache != null && canReuse(cache, now, latitude, longitude) -> {
                forecast(cache.hours, now, cache.fetchedAt, stale = true, offline = offline)
            }

            offline -> {
                WindForecast.Offline
            }

            else -> {
                WindForecast.Unavailable
            }
        }

    /** 지금 시각이 속한 정시부터 [PreRunConfig.WEATHER_FORECAST_HOURS]개를 보여 준다. 캐시를 다시 쓰면 지난 정시가 섞일 수 있다. */
    fun forecast(
        hours: List<WeatherHour>,
        now: Instant,
        fetchedAt: Instant,
        stale: Boolean = false,
        offline: Boolean = false,
    ): WindForecast.Loaded {
        val start = now.truncatedTo(ChronoUnit.HOURS)
        val shown =
            hours
                .filter { !it.at.isBefore(start) }
                .sortedBy { it.at }
                .take(PreRunConfig.WEATHER_FORECAST_HOURS)
        return WindForecast.Loaded(shown, WindRules.isStrong(shown), fetchedAt, stale, offline)
    }

    /** 서버에 보내는 좌표. 약 1km 단위라 10km 재요청 기준과 부딪히지 않는다. */
    fun roundCoordinate(value: Double): Double = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).toDouble()

    private fun isFresh(
        cache: CachedWind,
        now: Instant,
    ): Boolean = Duration.between(cache.fetchedAt, now) <= VALID
}
