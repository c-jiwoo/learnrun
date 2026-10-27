@file:UseSerializers(InstantSerializer::class, UuidSerializer::class)

package com.learnrun.core.data.friends

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.UuidSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import java.time.Instant
import java.util.UUID

/**
 * 014 contracts/openapi.yaml 앱 endpoint. 상태 코드와 오류 code는 호출한 쪽(FriendRepositoryImpl)이 판단하도록 [Response]로 받는다.
 * 쓰기는 온라인 전용이라 mutationId가 없다(research R10). fake flavor는 FakeFriendsApi로 구현한다.
 */
interface FriendsApi {
    /** 내 코드가 없으면 이 호출에서 발급한다. 만료된 요청은 내려 주지 않고, 거절된 보낸 요청도 만료 전까지 outgoing에 있다. */
    @GET("me/friends")
    suspend fun getFriendsHome(): Response<FriendsHomeDto>

    @POST("me/friend-code:reissue")
    suspend fun reissueFriendCode(): Response<FriendCodeDto>

    /** 201 REQUESTED 또는 BECAME_FRIENDS. 오류 code는 research R8 표. */
    @POST("me/friend-requests")
    suspend fun sendFriendRequest(
        @Body body: FriendRequestCreateDto,
    ): Response<FriendRequestResultDto>

    @POST("me/friend-requests/{requestId}:accept")
    suspend fun acceptFriendRequest(
        @Path("requestId") requestId: UUID,
    ): Response<FriendDto>

    @POST("me/friend-requests/{requestId}:reject")
    suspend fun rejectFriendRequest(
        @Path("requestId") requestId: UUID,
    ): Response<Unit>

    @DELETE("me/friends/{peerId}")
    suspend fun removeFriend(
        @Path("peerId") peerId: UUID,
    ): Response<Unit>

    @GET("me/blocks")
    suspend fun listBlocks(): Response<BlockListDto>

    @POST("me/blocks")
    suspend fun blockPeer(
        @Body body: BlockCreateDto,
    ): Response<Unit>

    @DELETE("me/blocks/{peerId}")
    suspend fun unblockPeer(
        @Path("peerId") peerId: UUID,
    ): Response<Unit>

    /** FCM token 등록·갱신(Phase 6). 같은 token이 다른 계정에 있으면 서버가 그 행을 지운다. */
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
        ): FriendsApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(FriendsApi::class.java)
    }
}

@Serializable
data class FriendCodeDto(
    val code: String,
    val shareUrl: String,
    val issuedAt: Instant,
)

@Serializable
data class FriendDto(
    val peerId: UUID,
    val nickname: String,
    val since: Instant,
)

@Serializable
data class FriendRequestItemDto(
    val requestId: UUID,
    val peerId: UUID,
    val nickname: String,
    val requestedAt: Instant,
    val expiresAt: Instant,
)

@Serializable
data class FriendsHomeDto(
    val code: FriendCodeDto,
    val friends: List<FriendDto>,
    val incoming: List<FriendRequestItemDto>,
    val outgoing: List<FriendRequestItemDto>,
    val friendLimit: Int,
    val serverTime: Instant,
)

/** [source]는 `MANUAL`·`LINK`(SC-001 측정용). */
@Serializable
data class FriendRequestCreateDto(
    val code: String,
    val source: String = "MANUAL",
)

/** [result]는 `REQUESTED`·`BECAME_FRIENDS`. 알 수 없는 값도 보존하려고 String으로 받는다(NetworkJson 규칙). */
@Serializable
data class FriendRequestResultDto(
    val result: String,
    val request: FriendRequestItemDto? = null,
    val friend: FriendDto? = null,
)

@Serializable
data class BlockCreateDto(
    val peerId: UUID,
)

@Serializable
data class BlockedPeerDto(
    val peerId: UUID,
    val nickname: String,
    val blockedAt: Instant,
)

@Serializable
data class BlockListDto(
    val blocks: List<BlockedPeerDto>,
)

/** contracts/openapi.yaml PushDevicePut. token 원문은 로그에 남기지 않는다. */
@Serializable
data class PushDevicePutDto(
    val fcmToken: String,
    val platform: String = "ANDROID",
    val appVersion: String,
) {
    override fun toString(): String = "PushDevicePutDto(fcmToken=***, platform=$platform, appVersion=$appVersion)"
}
