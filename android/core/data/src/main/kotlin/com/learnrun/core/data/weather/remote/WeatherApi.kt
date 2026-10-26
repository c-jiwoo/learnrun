@file:UseSerializers(InstantSerializer::class)

package com.learnrun.core.data.weather.remote

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.WeatherHourDto
import com.learnrun.core.domain.prerun.PreRunConfig
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * 005 contracts/weather-api.yaml `GET /weather/wind`. 좌표는 소수 둘째 자리로 줄여 보낸다.
 * 상태 코드는 호출한 쪽이 판단하도록 [Response]로 받는다. 실패는 모두 "날씨를 못 가져왔어요"로 처리한다.
 */
interface WeatherApi {
    @GET("weather/wind")
    suspend fun wind(
        @Query("lat") latitude: Double,
        @Query("lon") longitude: Double,
        @Query("hours") hours: Int = PreRunConfig.WEATHER_FORECAST_HOURS,
    ): Response<WindForecastDto>

    companion object {
        /** 시작 화면을 막지 않도록 재시도 없이 호출 전체를 5초로 자른다. [client]는 001 인증 client에 설정만 덧씌운다. */
        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): WeatherApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(
                    client
                        .newBuilder()
                        .retryOnConnectionFailure(false)
                        .callTimeout(PreRunConfig.WEATHER_REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                        .build(),
                ).addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(WeatherApi::class.java)
    }
}

/** [hours]는 정시 오름차순이고 제공자가 빠뜨린 시간은 없을 수 있다. [attribution]은 날씨 칸에 작게 표시한다. */
@Serializable
data class WindForecastDto(
    val provider: String,
    val issuedAt: Instant,
    val servedAt: Instant,
    val hours: List<WeatherHourDto>,
    val attribution: String,
)
