package com.learnrun.core.data.weather

import com.learnrun.core.data.db.UserDatabaseProvider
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
import com.learnrun.core.domain.tracking.LocationUpdates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/**
 * Room `weather_cache`를 먼저 보고 [WeatherFreshnessPolicy]가 다시 묻게 할 때만 서버에 묻는다. 실패 응답은 저장하지 않는다.
 * 006 [LocationUpdates]에는 마지막 위치 조회가 없어 첫 fix를 기다려 묻는다(research 4절).
 */
class WeatherRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val locations: LocationUpdates,
        private val api: WeatherApi,
        private val clock: Clock,
    ) : WeatherRepository {
        override fun forecasts(): Flow<WindForecast> =
            flow {
                emit(WindForecast.Loading)
                var cache = readCache()
                if (cache != null) {
                    val cached = WeatherFreshnessPolicy.onRefreshFailed(cache, clock.now())
                    if (cached is WindForecast.Loaded) emit(cached)
                }
                // 실패한 요청도 같은 위치·1시간 안에서는 다시 하지 않는다. fix마다 재시도하지 않기 위해서다.
                var lastQuery: CachedWind? = cache
                var firstFix = true
                locations.fixes().collect { fix ->
                    val usable = firstFix || fix.accuracyMeters <= PreRunConfig.GPS_READY_ACCURACY_M
                    firstFix = false
                    if (!usable) return@collect
                    val latitude = WeatherFreshnessPolicy.roundCoordinate(fix.latitude)
                    val longitude = WeatherFreshnessPolicy.roundCoordinate(fix.longitude)
                    val now = clock.now()
                    if (lastQuery?.let { WeatherFreshnessPolicy.canReuse(it, now, latitude, longitude) } == true) return@collect
                    lastQuery = CachedWind(now, latitude, longitude, emptyList())
                    val response = fetch(latitude, longitude)
                    if (response == null) {
                        emit(WeatherFreshnessPolicy.onRefreshFailed(cache, now))
                    } else {
                        val hours = response.hours.map { WeatherHour(it.at, it.windSpeedMps, it.windDirectionDegrees) }.filter(::isValid)
                        val fetched = CachedWind(now, latitude, longitude, hours)
                        cache = fetched
                        lastQuery = fetched
                        saveCache(fetched, response)
                        emit(WeatherFreshnessPolicy.forecast(hours, now))
                    }
                }
            }.catch { emit(WindForecast.Unavailable) } // 위치 권한이 없거나 위치 요청이 실패한 경우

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
