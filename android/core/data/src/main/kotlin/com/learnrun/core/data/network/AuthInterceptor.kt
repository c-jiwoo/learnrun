package com.learnrun.core.data.network

import com.learnrun.core.data.auth.TokenStore
import okhttp3.Interceptor
import okhttp3.Response

/**
 * 인증이 필요한 요청에 access token을 붙인다. [FoundationApi.NO_AUTH] 표시가 있는 공개 endpoint는 표시만 지우고 그대로 보낸다.
 * 토큰·요청 본문은 로그에 남기지 않는다.
 */
class AuthInterceptor(
    private val tokenStore: TokenStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(FoundationApi.NO_AUTH_HEADER) != null) {
            return chain.proceed(request.newBuilder().removeHeader(FoundationApi.NO_AUTH_HEADER).build())
        }
        val token = tokenStore.read()?.accessToken ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header(AUTHORIZATION, "$BEARER$token").build())
    }

    companion object {
        const val AUTHORIZATION = "Authorization"
        const val BEARER = "Bearer "
    }
}
