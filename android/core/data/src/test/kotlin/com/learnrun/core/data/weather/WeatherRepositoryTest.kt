package com.learnrun.core.data.weather

import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.learnrun.core.data.network.dto.WeatherHourDto
import com.learnrun.core.data.prerun.room.WeatherCacheEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.weather.remote.WeatherApi
import com.learnrun.core.data.weather.remote.WindForecastDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.prerun.FakeLocationUpdates
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** 바람 예보 저장소의 첫 fix 요청, 좌표 축소, 10km·1시간 재요청, 실패 시 캐시 미저장·오프라인 재사용을 검증한다(US4-4·5, SC-007). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeatherRepositoryTest {
    private val now = Instant.parse("2026-10-23T05:10:00Z")
    private val clock = FixedClock(now, ZoneId.of("Asia/Seoul"))
    private val locations = FakeLocationUpdates()
    private val api = StubWeatherApi(clock)
    private var online = true
    private lateinit var account: TestAccount
    private lateinit var repository: WeatherRepositoryImpl

    private val hours =
        listOf(
            WeatherHour(Instant.parse("2026-10-23T05:00:00Z"), 3.2, 270.0),
            WeatherHour(Instant.parse("2026-10-23T06:00:00Z"), 5.0, 280.0),
            WeatherHour(Instant.parse("2026-10-23T07:00:00Z"), 4.1, 290.0),
        )

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = WeatherRepositoryImpl(account.databases, locations, api, clock) { online }
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `GPS가 잡히기 전 첫 fix는 정확도와 상관없이 소수 둘째 자리 좌표로 묻는다`() =
        runTest {
            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())

                sendFix(accuracy = 150.0, latitude = 37.56789, longitude = 126.97812)

                assertEquals(loaded(fetchedAt = now), awaitItem())
                assertEquals(listOf(37.57 to 126.98), api.queries)
                assertEquals(now, cached()?.fetchedAt)
                assertEquals(37.57, cached()?.queryLatitude)
            }
        }

    @Test
    fun `이후에는 정확한 fix가 질의 위치에서 10km 넘게 벗어날 때만 다시 묻는다`() =
        runTest {
            repository.forecasts().test {
                skipItems(1)
                sendFix(accuracy = 150.0)
                awaitItem()

                sendFix(accuracy = 150.0, latitude = QUERY_LAT + 0.2) // 22km지만 GPS가 잡히지 않은 fix
                sendFix(accuracy = 5.0, latitude = QUERY_LAT + 9.0 / 111.2)
                sendFix(accuracy = 5.0, latitude = QUERY_LAT + 11.0 / 111.2)

                assertTrue(awaitItem() is WindForecast.Loaded)
                assertEquals(listOf(QUERY_LAT to QUERY_LON, 37.67 to QUERY_LON), api.queries)
            }
        }

    @Test
    fun `응답이 5초를 넘기면 Unavailable이고 캐시에 남기지 않는다`() =
        runTest {
            api.delayMs = 6_000

            repository.forecasts().test {
                skipItems(1)
                sendFix(accuracy = 5.0)

                assertEquals(WindForecast.Unavailable, awaitItem())
                assertNull(cached())
            }
        }

    @Test
    fun `서버가 실패를 돌려주면 Unavailable이고 캐시에 남기지 않는다`() =
        runTest {
            api.status = 503

            repository.forecasts().test {
                skipItems(1)
                sendFix(accuracy = 5.0)

                assertEquals(WindForecast.Unavailable, awaitItem())
                assertNull(cached())
            }
        }

    @Test
    fun `1시간 안에 받은 값은 바로 보여 주고 다시 묻지 않는다`() =
        runTest {
            api.status = 503
            storeCache(fetchedAgo = Duration.ofMinutes(30))

            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())
                // 일부러 다시 묻지 않은 값이라 보관본(stale) 표시를 붙이지 않는다.
                assertEquals(loaded(fetchedAt = now.minus(Duration.ofMinutes(30))), awaitItem())

                sendFix(accuracy = 5.0)
                expectNoEvents()
                assertEquals(emptyList<Pair<Double, Double>>(), api.queries)
            }
        }

    @Test
    fun `1시간 넘은 값은 다시 받지 못하면 쓰지 않는다`() =
        runTest {
            api.status = 503
            storeCache(fetchedAgo = Duration.ofMinutes(61))

            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())

                sendFix(accuracy = 5.0)

                assertEquals(WindForecast.Unavailable, awaitItem())
                assertEquals(listOf(QUERY_LAT to QUERY_LON), api.queries)
            }
        }

    @Test
    fun `위치 요청 오류가 나면 잠시 뒤 다시 구독해 날씨를 받는다`() =
        runTest {
            var failures = 1
            val flaky =
                object : LocationUpdates by locations {
                    // 위임은 인자 없는 fixes()도 원본으로 보내므로 함께 재정의한다.
                    override fun fixes(): Flow<LocationFix> = fixes {}

                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow {
                            if (failures-- > 0) throw IllegalStateException("registration failed")
                            emitAll(locations.fixes(onRegistered))
                        }
                }

            WeatherRepositoryImpl(account.databases, flaky, api, clock) { online }.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())
                assertEquals(WindForecast.Unavailable, awaitItem())

                sendFix(accuracy = 150.0)

                assertEquals(loaded(fetchedAt = now), awaitItem())
            }
        }

    @Test
    fun `위치 권한이 없다가 생기면 화면을 다시 열지 않아도 날씨를 받는다`() =
        runTest {
            var granted = false
            val guarded =
                object : LocationUpdates by locations {
                    override fun fixes(): Flow<LocationFix> = fixes {}

                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow {
                            if (!granted) throw SecurityException("no location permission")
                            emitAll(locations.fixes(onRegistered))
                        }
                }

            WeatherRepositoryImpl(account.databases, guarded, api, clock) { online }.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())
                assertEquals(WindForecast.Unavailable, awaitItem())

                granted = true
                sendFix(accuracy = 150.0)

                assertEquals(loaded(fetchedAt = now), awaitItem())
            }
        }

    @Test
    fun `요청이 실패하면 1분 뒤 다음 fix에서 정확도와 상관없이 다시 묻는다`() =
        runTest {
            api.status = 503

            repository.forecasts().test {
                skipItems(1)
                sendFix(accuracy = 5.0)
                assertEquals(WindForecast.Unavailable, awaitItem())

                clock.advance(Duration.ofSeconds(30))
                sendFix(accuracy = 5.0)
                api.status = 200
                clock.advance(Duration.ofSeconds(31))
                sendFix(accuracy = 150.0)

                assertEquals(loaded(fetchedAt = now.plus(Duration.ofSeconds(61))), awaitItem())
                assertEquals(2, api.queries.size)
            }
        }

    @Test
    fun `빈 hours 응답은 캐시하지 않고 Unavailable이다`() =
        runTest {
            api.emptyHours = true

            repository.forecasts().test {
                skipItems(1)
                sendFix(accuracy = 5.0)

                assertEquals(WindForecast.Unavailable, awaitItem())
                assertNull(cached())
            }
        }

    @Test
    fun `1시간 안 캐시라도 10km 넘게 떨어진 곳에서 다시 받지 못하면 그 예보를 쓰지 않는다`() =
        runTest {
            api.status = 503
            storeCache(fetchedAgo = Duration.ofMinutes(30))

            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())
                assertEquals(loaded(fetchedAt = now.minus(Duration.ofMinutes(30))), awaitItem())

                sendFix(accuracy = 5.0, latitude = QUERY_LAT + 0.2)

                assertEquals(WindForecast.Unavailable, awaitItem())
            }
        }

    @Test
    fun `인터넷 없이 열면 1시간 안 보관본을 받은 시각과 함께 stale로 보여 준다`() =
        runTest {
            online = false
            storeCache(fetchedAgo = Duration.ofMinutes(12))

            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())
                assertEquals(loaded(fetchedAt = now.minus(Duration.ofMinutes(12)), stale = true, offline = true), awaitItem())

                sendFix(accuracy = 5.0)
                expectNoEvents()
                assertEquals(emptyList<Pair<Double, Double>>(), api.queries)
            }
        }

    @Test
    fun `인터넷 없이 열었고 보관본이 없으면 Offline이다`() =
        runTest {
            online = false
            storeCache(fetchedAgo = Duration.ofMinutes(61))

            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())
                assertEquals(WindForecast.Offline, awaitItem())

                sendFix(accuracy = 5.0)
                assertEquals(WindForecast.Offline, awaitItem())
                // 인터넷이 없으면 서버에 묻지 않는다.
                assertEquals(emptyList<Pair<Double, Double>>(), api.queries)
            }
        }

    @Test
    fun `인터넷 없이 보관본을 보여 주다가 연결되면 1분 뒤 다시 받아 stale을 걷어 낸다`() =
        runTest {
            online = false
            storeCache(fetchedAgo = Duration.ofMinutes(12))

            repository.forecasts().test {
                skipItems(2)
                sendFix(accuracy = 5.0)

                online = true
                clock.advance(Duration.ofSeconds(61))
                sendFix(accuracy = 5.0)

                assertEquals(loaded(fetchedAt = now.plus(Duration.ofSeconds(61))), awaitItem())
                assertEquals(1, api.queries.size)
            }
        }

    @Test
    fun `1분 뒤 다시 물을 때도 인터넷이 없으면 보관본을 stale로 그대로 둔다`() =
        runTest {
            online = false
            storeCache(fetchedAgo = Duration.ofMinutes(12))

            repository.forecasts().test {
                skipItems(2)
                sendFix(accuracy = 5.0)

                clock.advance(Duration.ofSeconds(61))
                sendFix(accuracy = 5.0)

                assertEquals(loaded(fetchedAt = now.minus(Duration.ofMinutes(12)), stale = true, offline = true), awaitItem())
                assertEquals(emptyList<Pair<Double, Double>>(), api.queries)
            }
        }

    @Test
    fun `연결된 뒤 다시 받기가 서버 오류로 실패하면 보관본을 오프라인 표시 없이 stale로 둔다`() =
        runTest {
            online = false
            storeCache(fetchedAgo = Duration.ofMinutes(12))

            repository.forecasts().test {
                skipItems(2)
                sendFix(accuracy = 5.0)

                online = true
                api.status = 503
                clock.advance(Duration.ofSeconds(61))
                sendFix(accuracy = 5.0)

                assertEquals(loaded(fetchedAt = now.minus(Duration.ofMinutes(12)), stale = true, offline = false), awaitItem())
                assertEquals(1, api.queries.size)
            }
        }

    private fun loaded(
        fetchedAt: Instant,
        stale: Boolean = false,
        offline: Boolean = false,
    ) = WindForecast.Loaded(hours, strongWind = true, fetchedAt = fetchedAt, stale = stale, offline = offline)

    private suspend fun ReceiveTurbine<WindForecast>.sendFix(
        accuracy: Double,
        latitude: Double = QUERY_LAT,
        longitude: Double = QUERY_LON,
    ) {
        locations.fixSubscribers.first { it > 0 }
        locations.emit(FakeLocationUpdates.fix(accuracy, elapsedRealtimeNanos = 0, latitude = latitude, longitude = longitude))
    }

    private fun dao() =
        account.databases.current.value!!
            .database
            .weatherCacheDao()

    private fun cached(): WeatherCacheEntity? = runBlocking { dao().get(account.userId.toString()) }

    private fun storeCache(fetchedAgo: Duration) =
        runBlocking {
            dao().upsert(
                WeatherCacheEntity(
                    userId = account.userId.toString(),
                    fetchedAt = now.minus(fetchedAgo),
                    queryLatitude = QUERY_LAT,
                    queryLongitude = QUERY_LON,
                    issuedAt = Instant.parse("2026-10-23T04:30:00Z"),
                    hours = hours,
                ),
            )
        }

    private inner class StubWeatherApi(
        private val clock: Clock,
    ) : WeatherApi {
        val queries = mutableListOf<Pair<Double, Double>>()
        var delayMs = 0L
        var status = 200
        var emptyHours = false

        override suspend fun wind(
            latitude: Double,
            longitude: Double,
            hours: Int,
        ): Response<WindForecastDto> {
            queries += latitude to longitude
            delay(delayMs)
            if (status != 200) {
                return Response.error(status, "{}".toResponseBody("application/json".toMediaType()))
            }
            return Response.success(
                WindForecastDto(
                    provider = "FAKE",
                    issuedAt = Instant.parse("2026-10-23T04:30:00Z"),
                    servedAt = clock.now(),
                    hours =
                        if (emptyHours) {
                            emptyList()
                        } else {
                            this@WeatherRepositoryTest.hours.map { WeatherHourDto(it.at, it.windSpeedMps, it.windDirectionDegrees) }
                        },
                    attribution = "기상청",
                ),
            )
        }
    }

    private companion object {
        const val QUERY_LAT = 37.57
        const val QUERY_LON = 126.98
    }
}
