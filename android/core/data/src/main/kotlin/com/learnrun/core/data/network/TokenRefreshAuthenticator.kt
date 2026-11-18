package com.learnrun.core.data.network

import com.learnrun.core.data.auth.StoredTokens
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.data.network.dto.RefreshRequestDto
import com.learnrun.core.data.network.dto.TokenPairDto
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.runBlocking
import okhttp3.Authenticator
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import java.io.IOException

/**
 * 401을 받으면 refresh를 한 번만 하고 원래 요청을 새 토큰으로 다시 보낸다.
 * - 토큰 없이 보낸 요청(공개 endpoint·refresh 자체)과 이미 재시도한 요청은 다시 refresh하지 않는다.
 * - 동시에 여러 요청이 401을 받으면 먼저 갱신한 토큰을 같이 쓴다.
 * - refresh가 401·403으로 거절되면(재사용·삭제 계정) 토큰을 지운다. 네트워크 실패는 토큰을 남긴다.
 */
class TokenRefreshAuthenticator(
    private val tokenStore: TokenStore,
    private val refresher: TokenRefresher,
) : Authenticator {
    private val lock = Any()

    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        val request = response.request
        val sentToken = request.header(AuthInterceptor.AUTHORIZATION)?.removePrefix(AuthInterceptor.BEARER) ?: return null
        if (response.priorResponse != null) return null
        synchronized(lock) {
            val current = tokenStore.read() ?: return null
            val owner = request.tag(StoredTokens::class.java)?.userId ?: return null
            if (current.userId != owner) return null
            if (current.accessToken != sentToken) return request.withToken(current.accessToken)
            return when (val result = refresher.refresh(current.refreshToken)) {
                is RefreshResult.Refreshed -> {
                    val pair = result.tokens
                    val renewed =
                        StoredTokens(pair.accessToken, pair.refreshToken, Id(pair.userId), pair.accountHint ?: current.accountHint)
                    if (renewed.userId != owner || !tokenStore.replaceIfCurrent(current, renewed)) return null
                    request.withToken(renewed.accessToken)
                }

                RefreshResult.Rejected -> {
                    tokenStore.replaceIfCurrent(current, null)
                    null
                }

                RefreshResult.Failed -> {
                    null
                }
            }
        }
    }

    private fun Request.withToken(token: String): Request =
        newBuilder().header(AuthInterceptor.AUTHORIZATION, "${AuthInterceptor.BEARER}$token").build()
}

sealed interface RefreshResult {
    class Refreshed(
        val tokens: TokenPairDto,
    ) : RefreshResult

    // 서버가 refresh를 거절했다. 다시 로그인해야 한다.
    data object Rejected : RefreshResult

    // 네트워크·일시 장애. 토큰은 그대로 둔다.
    data object Failed : RefreshResult
}

/** OkHttp 스레드에서 동기로 부른다. */
fun interface TokenRefresher {
    fun refresh(refreshToken: String): RefreshResult
}

/** [FoundationApi.refreshSession]으로 갱신한다. client → authenticator → api 순환을 피하려고 api를 늦게 받는다. */
class ApiTokenRefresher(
    private val api: () -> FoundationApi,
) : TokenRefresher {
    override fun refresh(refreshToken: String): RefreshResult =
        try {
            val response = runBlocking { api().refreshSession(RefreshRequestDto(refreshToken)) }
            val body = response.body()
            when {
                response.isSuccessful && body != null -> RefreshResult.Refreshed(body)
                response.code() == 401 || response.code() == 403 -> RefreshResult.Rejected
                else -> RefreshResult.Failed
            }
        } catch (_: IOException) {
            RefreshResult.Failed
        }
}
