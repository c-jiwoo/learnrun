package com.learnrun.core.data.weather.remote

import com.learnrun.core.data.network.dto.WeatherHourDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.time.Duration
import java.time.temporal.ChronoUnit

/**
 * 서버 없이 `GET /weather/wind` 계약대로 답하는 fake(fake flavor 전용). [behavior]로 성공·실패·지연을 바꾼다.
 * 기본 성공 값은 두 번째 시간이 5m/s라 강풍 안내까지 확인할 수 있다.
 */
class FakeWeatherApi(
    private val clock: Clock = SystemClock,
    @Volatile var behavior: Behavior = Behavior.Success(),
) : WeatherApi {
    sealed interface Behavior {
        data class Success(
            val speedsMps: List<Double> = listOf(3.2, 5.0, 4.1, 2.6, 1.9, 3.3),
        ) : Behavior

        /** 기상청 장애처럼 503 `WEATHER_UNAVAILABLE`. */
        data object Failure : Behavior

        data class Delayed(
            val delayMs: Long,
            val then: Behavior = Success(),
        ) : Behavior
    }

    override suspend fun wind(
        latitude: Double,
        longitude: Double,
        hours: Int,
    ): Response<WindForecastDto> = respond(behavior, hours)

    private suspend fun respond(
        behavior: Behavior,
        hours: Int,
    ): Response<WindForecastDto> =
        when (behavior) {
            is Behavior.Delayed -> {
                delay(behavior.delayMs)
                respond(behavior.then, hours)
            }

            Behavior.Failure -> {
                Response.error(
                    503,
                    """{"error":{"code":"WEATHER_UNAVAILABLE","message":"지금은 바람 예보를 가져올 수 없어요.","traceId":"fake","details":{}}}"""
                        .toResponseBody("application/json".toMediaType()),
                )
            }

            is Behavior.Success -> {
                val now = clock.now()
                val start = now.truncatedTo(ChronoUnit.HOURS)
                Response.success(
                    WindForecastDto(
                        provider = "FAKE",
                        issuedAt = start.minus(Duration.ofMinutes(30)),
                        servedAt = now,
                        hours =
                            behavior.speedsMps.take(hours).mapIndexed { index, speed ->
                                WeatherHourDto(start.plus(Duration.ofHours(index.toLong())), speed, (270.0 + index * 10) % 360)
                            },
                        attribution = "기상청",
                    ),
                )
            }
        }
}
