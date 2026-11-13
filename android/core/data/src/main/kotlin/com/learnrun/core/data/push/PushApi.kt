package com.learnrun.core.data.push

import com.learnrun.core.data.network.NetworkJson
import kotlinx.serialization.Serializable
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.PUT
import retrofit2.http.Path
import java.util.UUID

/** FCM token을 서버 `push_devices`에 등록·삭제한다. 018 주간 리포트 알림이 쓴다. fake flavor는 응답만 흉내 낸다. */
interface PushApi {
    @PUT("me/push-devices/{deviceId}")
    suspend fun putPushDevice(
        @Path("deviceId") deviceId: UUID,
        @Body body: PushDevicePutDto,
    ): Response<Unit>

    /** 없어도 204다. */
    @DELETE("me/push-devices/{deviceId}")
    suspend fun deletePushDevice(
        @Path("deviceId") deviceId: UUID,
    ): Response<Unit>

    companion object {
        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): PushApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(PushApi::class.java)
    }
}

/** PUT /me/push-devices/{deviceId} 본문. token 원문은 로그에 남기지 않는다. */
@Serializable
data class PushDevicePutDto(
    val fcmToken: String,
    val platform: String = "ANDROID",
    val appVersion: String,
) {
    override fun toString(): String = "PushDevicePutDto(fcmToken=***, platform=$platform, appVersion=$appVersion)"
}
