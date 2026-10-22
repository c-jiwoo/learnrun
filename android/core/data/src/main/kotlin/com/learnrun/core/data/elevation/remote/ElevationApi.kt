package com.learnrun.core.data.elevation.remote

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.domain.report.elevation.ElevationRepository
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

/**
 * 009 contracts/openapi.yaml `POST /elevation:lookup`. 상태 코드는 호출한 쪽이 판단하도록 [Response]로 받는다.
 * fake flavor는 DEM이 없는 서버처럼 503을 돌려주는 FakeElevationApi를 쓴다.
 */
interface ElevationApi {
    // "elevation:lookup"을 그대로 쓰면 "elevation:"이 URL scheme으로 읽혀 기준 주소에 붙지 않는다.
    @POST("./elevation:lookup")
    suspend fun lookup(
        @Body body: ElevationLookupRequestDto,
    ): Response<ElevationLookupResponseDto>

    companion object {
        /**
         * 종료 처리에서 한 번만 부르는 조회라 재시도하지 않고(연결 실패 자동 재시도도 끈다) 호출 전체를 1.5초로 자른다.
         * [client]는 001 인증 client를 그대로 받아 설정만 덧씌운다.
         */
        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): ElevationApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(
                    client
                        .newBuilder()
                        .retryOnConnectionFailure(false)
                        .callTimeout(ElevationRepository.TIMEOUT_MS, TimeUnit.MILLISECONDS)
                        .build(),
                ).addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(ElevationApi::class.java)
    }
}

@Serializable
data class LatLngDto(
    val latitude: Double,
    val longitude: Double,
)

/** 경로를 누적 거리 10m 간격으로 뽑은 점. runId·시각·누적 거리는 보내지 않는다. */
@Serializable
data class ElevationLookupRequestDto(
    val points: List<LatLngDto>,
)

/** [elevationsMeters]는 요청 points와 같은 길이·순서이고 데이터 없음(바다·타일 밖)은 null이다. */
@Serializable
data class ElevationLookupResponseDto(
    val dataset: String,
    val elevationsMeters: List<Double?>,
)
