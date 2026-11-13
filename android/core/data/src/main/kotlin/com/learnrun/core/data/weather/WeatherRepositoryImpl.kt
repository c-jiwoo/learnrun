package com.learnrun.core.data.weather

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.network.NetworkAvailability
import com.learnrun.core.data.prerun.room.WeatherCacheEntity
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.weather.remote.WeatherApi
import com.learnrun.core.data.weather.remote.WindForecastDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.PreRunConfig
import com.learnrun.core.domain.prerun.WeatherFreshnessPolicy
import com.learnrun.core.domain.prerun.WeatherRepository
import com.learnrun.core.domain.prerun.model.CachedWind
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import javax.inject.Inject

/**
 * Room `weather_cache`를 먼저 보고 [WeatherFreshnessPolicy]가 다시 묻게 할 때만 서버에 묻는다. 실패 응답은 저장하지 않는다.
 * 006 [LocationUpdates]에는 마지막 위치 조회가 없어 첫 fix를 기다려 묻는다(research 4절).
 * 인터넷이 없거나 새로 받지 못해 보관본을 보여 줄 때는 `stale`(인터넷이 없으면 `offline`도)로 내고, 보관본도 없으면 오프라인일 때 [WindForecast.Offline]을 낸다(019 FR-024).
 */
class WeatherRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val locations: LocationUpdates,
        private val api: WeatherApi,
        private val clock: Clock,
        private val network: NetworkAvailability,
    ) : WeatherRepository {
        override fun forecasts(): Flow<WindForecast> =
            flow {
                var shown: WindForecast = WindForecast.Loading

                suspend fun show(value: WindForecast) {
                    shown = value
                    emit(value)
                }
                show(WindForecast.Loading)
                var cache = readCache()
                val offlineAtStart = !network.isOnline()
                when (val cached = WeatherFreshnessPolicy.cached(cache, clock.now(), offline = offlineAtStart)) {
                    null -> if (offlineAtStart) show(WindForecast.Offline)
                    else -> show(cached)
                }
                // 성공한 질의만 1시간·10km 재사용 판단에 쓴다. 실패는 시각만 기억해 짧게 기다린 뒤 다시 묻는다.
                // 인터넷 없이 시작하면 실패로 치고, 연결되면 1시간 안 보관본이라도 다시 받아 "오프라인" 표시를 걷어 낸다.
                var lastQuery: CachedWind? = cache
                var lastFailure: Instant? = if (offlineAtStart) clock.now() else null
                var firstFix = true
                locationEvents().collect { event ->
                    if (event !is LocationEvent.Fix) {
                        // 위치를 다시 구독하는 동안 보이던 예보는 그대로 둔다.
                        if (shown !is WindForecast.Loaded && shown != WindForecast.Offline) show(WindForecast.Unavailable)
                        return@collect
                    }
                    val fix = event.fix
                    val latitude = WeatherFreshnessPolicy.roundCoordinate(fix.latitude)
                    val longitude = WeatherFreshnessPolicy.roundCoordinate(fix.longitude)
                    val now = clock.now()
                    val stale = lastQuery?.let { WeatherFreshnessPolicy.canReuse(it, now, latitude, longitude) } != true
                    val failedAt = lastFailure
                    val request =
                        when {
                            firstFix -> stale
                            failedAt != null -> Duration.between(failedAt, now).toMillis() >= PreRunConfig.WEATHER_RETRY_AFTER_FAILURE_MS
                            else -> fix.accuracyMeters <= PreRunConfig.GPS_READY_ACCURACY_M && stale
                        }
                    firstFix = false
                    if (!request) return@collect
                    // 인터넷이 없으면 요청 시간 제한까지 기다리지 않고 바로 실패로 본다.
                    val response = if (network.isOnline()) fetch(latitude, longitude) else null
                    val hours =
                        response
                            ?.hours
                            ?.map { WeatherHour(it.at, it.windSpeedMps, it.windDirectionDegrees) }
                            ?.filter(::isValid)
                            .orEmpty()
                    if (response == null || hours.isEmpty()) {
                        // 빈 응답도 실패로 보고 캐시하지 않는다.
                        lastFailure = now
                        show(WeatherFreshnessPolicy.onRefreshFailed(cache, now, latitude, longitude, offline = !network.isOnline()))
                    } else {
                        val fetched = CachedWind(now, latitude, longitude, hours)
                        cache = fetched
                        lastQuery = fetched
                        lastFailure = null
                        saveCache(fetched, response)
                        show(WeatherFreshnessPolicy.forecast(hours, now, fetchedAt = now))
                    }
                }
            }.catch { emit(WindForecast.Unavailable) } // 위치 권한이 없는 경우

        // 권한 외 위치 요청 오류(등록 실패 등)는 잠시 뒤 다시 구독한다. 권한 오류는 GPS 권한 카드가 맡으므로 끝낸다.
        private fun locationEvents(): Flow<LocationEvent> =
            locations
                .fixes()
                .map<LocationFix, LocationEvent> { LocationEvent.Fix(it) }
                .retryWhen { cause, _ ->
                    if (cause is SecurityException) {
                        false
                    } else {
                        emit(LocationEvent.Error)
                        delay(PreRunConfig.WEATHER_LOCATION_RETRY_MS)
                        true
                    }
                }

        private sealed interface LocationEvent {
            data class Fix(
                val fix: LocationFix,
            ) : LocationEvent

            data object Error : LocationEvent
        }

        private suspend fun fetch(
            latitude: Double,
            longitude: Double,
        ): WindForecastDto? =
            withTimeoutOrNull(PreRunConfig.WEATHER_REQUEST_TIMEOUT_MS) {
                try {
                    api.wind(latitude, longitude).takeIf { it.isSuccessful }?.body()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }

        // 열린 계정 DB에 접근하는 도구가 write뿐이라 읽기에도 쓴다. 이 블록은 쓰지 않는다.
        private suspend fun readCache(): CachedWind? =
            databases
                .write { db, userId ->
                    val stored = db.weatherCacheDao().get(userId.toString())
                    DomainResult.Success(stored?.let { CachedWind(it.fetchedAt, it.queryLatitude, it.queryLongitude, it.hours) })
                }.getOrNull()

        private suspend fun saveCache(
            cache: CachedWind,
            response: WindForecastDto,
        ) {
            databases.write { db, userId ->
                db.weatherCacheDao().upsert(
                    WeatherCacheEntity(
                        userId = userId.toString(),
                        fetchedAt = cache.fetchedAt,
                        queryLatitude = cache.queryLatitude,
                        queryLongitude = cache.queryLongitude,
                        issuedAt = response.issuedAt,
                        hours = cache.hours,
                    ),
                )
                DomainResult.Success(Unit)
            }
        }

        private fun isValid(hour: WeatherHour): Boolean = hour.validate() is DomainResult.Success
    }
