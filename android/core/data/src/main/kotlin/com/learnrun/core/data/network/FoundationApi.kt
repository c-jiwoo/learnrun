package com.learnrun.core.data.network

import com.learnrun.core.data.network.dto.AuthChallengeDto
import com.learnrun.core.data.network.dto.AvatarSavedDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentDocumentDto
import com.learnrun.core.data.network.dto.ConsentRecordDto
import com.learnrun.core.data.network.dto.ConsentViewDto
import com.learnrun.core.data.network.dto.ConsentWithdrawDto
import com.learnrun.core.data.network.dto.DataResetReceiptDto
import com.learnrun.core.data.network.dto.DeletionChallengeDto
import com.learnrun.core.data.network.dto.DeletionReceiptDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.GoogleSignInDto
import com.learnrun.core.data.network.dto.NicknameAvailabilityDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.RefreshRequestDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.TokenPairDto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.UUID

/**
 * openapi.yaml 1.1.0 `/api/v1` 계약. 상태 코드·Retry-After를 호출한 쪽이 판단하도록 모두 [Response]로 받는다.
 * fake flavor는 같은 인터페이스를 FakeFoundationApi로 구현한다.
 * `security: []`인 endpoint는 [NO_AUTH] 헤더로 표시해 [AuthInterceptor]가 토큰을 붙이지 않게 한다.
 */
interface FoundationApi {
    @Headers(NO_AUTH)
    @POST("auth/challenges")
    suspend fun createAuthChallenge(): Response<AuthChallengeDto>

    @Headers(NO_AUTH)
    @POST("auth/google")
    suspend fun signInGoogle(
        @Body body: GoogleSignInDto,
    ): Response<TokenPairDto>

    @Headers(NO_AUTH)
    @POST("auth/refresh")
    suspend fun refreshSession(
        @Body body: RefreshRequestDto,
    ): Response<TokenPairDto>

    @POST("auth/logout")
    suspend fun logout(): Response<Unit>

    @POST("me/deletion-challenges")
    suspend fun createDeletionChallenge(): Response<DeletionChallengeDto>

    @DELETE("me")
    suspend fun deleteAccount(
        @Header("X-Deletion-Confirmation") confirmationToken: String,
    ): Response<DeletionReceiptDto>

    // 001 US7 기록 초기화. 확인 token은 계정 삭제와 같은 모양이지만 서로 섞어 쓸 수 없다.
    @POST("me/data-reset-challenges")
    suspend fun createDataResetChallenge(): Response<DeletionChallengeDto>

    @POST("me/data-reset")
    suspend fun resetData(
        @Header("X-Reset-Confirmation") confirmationToken: String,
    ): Response<DataResetReceiptDto>

    @GET("me/profile")
    suspend fun getProfile(): Response<ProfileViewDto>

    @PATCH("me/profile")
    suspend fun patchProfile(
        @Body body: ProfilePatchDto,
    ): Response<ProfileViewDto>

    // 1.8.0(019 FR-019). 본문은 JPEG 바이트 그대로다. 413 AVATAR_TOO_LARGE, 415 AVATAR_TYPE.
    @PUT("me/avatar")
    suspend fun putAvatar(
        @Body jpeg: RequestBody,
    ): Response<AvatarSavedDto>

    @DELETE("me/avatar")
    suspend fun deleteAvatar(): Response<Unit>

    // User.avatarUrl(/api/v1/me/avatar?v=…)을 그대로 넘긴다. 서버 origin 기준 경로라 base URL의 /api/v1/을 다시 붙이지 않는다.
    @GET
    suspend fun getAvatar(
        @Url url: String,
    ): Response<ResponseBody>

    @Headers(NO_AUTH)
    @GET("consent-documents")
    suspend fun getConsentDocuments(): Response<List<ConsentDocumentDto>>

    // 1.8.0. 주소별 분당 30회다. 가입 전에는 저장된 토큰이 없어 토큰 없이 나간다. 로그인한 뒤에는 토큰을 붙여야
    // 서버가 내 지금 닉네임(대소문자만 바꾼 것 포함)을 이미 쓰는 이름으로 보지 않는다(019 U9, 2026-11-15 실기기).
    @GET("nicknames/availability")
    suspend fun getNicknameAvailability(
        @Query("nickname") nickname: String,
    ): Response<NicknameAvailabilityDto>

    @GET("me/consents")
    suspend fun getConsents(): Response<ConsentViewDto>

    @POST("me/consents")
    suspend fun recordConsent(
        @Body body: ConsentCreateDto,
    ): Response<ConsentRecordDto>

    @POST("me/consents/{consentId}/withdraw")
    suspend fun withdrawConsent(
        @Path("consentId") consentId: UUID,
        @Body body: ConsentWithdrawDto,
    ): Response<ConsentRecordDto>

    @POST("me/runs:sync")
    suspend fun syncRuns(
        @Body body: RunBatchDto,
    ): Response<BatchResultDto>

    @GET("me/runs")
    suspend fun listRuns(
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int? = null,
    ): Response<RunPageDto>

    @GET("me/foundation")
    suspend fun getFoundation(): Response<FoundationStateDto>

    @POST("me/foundation:sync")
    suspend fun syncFoundation(
        @Body body: FoundationMutationDto,
    ): Response<FoundationStateDto>

    companion object {
        const val NO_AUTH_HEADER = "X-LearnRun-No-Auth"
        const val NO_AUTH = "$NO_AUTH_HEADER: true"
        const val LOCAL_BASE_URL = "http://localhost:8080/api/v1/"

        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): FoundationApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(FoundationApi::class.java)
    }
}
