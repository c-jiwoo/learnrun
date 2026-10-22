package com.learnrun.core.data.elevation

import com.learnrun.core.data.elevation.remote.ElevationApi
import com.learnrun.core.data.elevation.remote.ElevationLookupRequestDto
import com.learnrun.core.data.elevation.remote.ElevationLookupResponseDto
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import javax.inject.Singleton

/**
 * fake flavor: DEM 타일이 없는 서버처럼 늘 503 `ELEVATION_UNAVAILABLE`을 돌려준다.
 * EC2에 DEM을 올리기 전 실제 앱과 같은 조회 실패 경로(006 기기 고도 GAP, 고도 그래프 "없음")로 돈다.
 */
class FakeElevationApi : ElevationApi {
    override suspend fun lookup(body: ElevationLookupRequestDto): Response<ElevationLookupResponseDto> =
        Response.error(
            503,
            """{"error":{"code":"ELEVATION_UNAVAILABLE","message":"DEM 타일이 없어요.","traceId":"fake","details":{}}}"""
                .toResponseBody("application/json".toMediaType()),
        )
}

@Module
@InstallIn(SingletonComponent::class)
object ElevationApiModule {
    @Provides
    @Singleton
    fun elevationApi(): ElevationApi = FakeElevationApi()
}
