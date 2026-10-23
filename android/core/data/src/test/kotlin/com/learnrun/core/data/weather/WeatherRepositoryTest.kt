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
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.prerun.FakeLocationUpdates
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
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
        repository = WeatherRepositoryImpl(account.databases, locations, api, clock)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `GPS가 잡히기 전 첫 fix는 정확도와 상관없이 소수 둘째 자리 좌표로 묻는다`() =
        runTest {
            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())

                sendFix(accuracy = 150.0, latitude = 37.56789, longitude = 126.97812)

                assertEquals(WindForecast.Loaded(hours, strongWind = true), awaitItem())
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
    fun `오프라인에서 다시 들어와도 1시간 안에 받은 값은 바로 보여 주고 다시 묻지 않는다`() =
        runTest {
            api.status = 503
            storeCache(fetchedAgo = Duration.ofMinutes(30))

            repository.forecasts().test {
                assertEquals(WindForecast.Loading, awaitItem())
                assertEquals(WindForecast.Loaded(hours, strongWind = true), awaitItem())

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
                    hours = this@WeatherRepositoryTest.hours.map { WeatherHourDto(it.at, it.windSpeedMps, it.windDirectionDegrees) },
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
