package com.learnrun.core.data.network

import com.learnrun.core.data.auth.DataResetMarkers
import com.learnrun.core.data.auth.StoredTokens
import com.learnrun.core.data.auth.TokenStore
import com.learnrun.core.domain.model.Id
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/**
 * 인증이 필요한 요청에 access token을 붙인다. [FoundationApi.NO_AUTH] 표시가 있는 공개 endpoint는 표시만 지우고 그대로 보낸다.
 * 토큰·요청 본문은 로그에 남기지 않는다.
 * [resetMarkers]가 있으면 계정 데이터를 바꾸는 요청에 이 기기 DB가 기준으로 삼은 기록 초기화 시각([DATA_RESET_HEADER], 001 US7 FR-036)을 붙인다.
 * 서버는 마지막 초기화 시각과 다르면 409 `DATA_RESET_STALE`로 거절한다.
 * [openedAccount]가 있으면 토큰 주인과 열린 계정 DB가 다를 때 보내지 않고, 응답이 왔을 때 계정이 바뀌었으면 버린다(S15P31E104-415).
 * 다른 계정 응답이 열린 계정 DB에 저장되거나 열린 계정의 변경이 다른 계정으로 올라가지 않게 한다. DB가 닫혀 있으면(로그인 중) 막지 않는다.
 */
class AuthInterceptor(
    private val tokenStore: TokenStore,
    private val resetMarkers: DataResetMarkers? = null,
    private val openedAccount: (() -> Id?)? = null,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.header(FoundationApi.NO_AUTH_HEADER) != null) {
            return chain.proceed(request.newBuilder().removeHeader(FoundationApi.NO_AUTH_HEADER).build())
        }
        val tokens = tokenStore.read() ?: return chain.proceed(request)
        val builder = request.newBuilder().tag(StoredTokens::class.java, tokens).header(AUTHORIZATION, "$BEARER${tokens.accessToken}")
        // 초기화 시각을 모르는 동안(응답을 놓쳐 기기 DB만 지운 상태)은 보내지 않는다. 틀린 값으로 새 변경이 버려지지 않게 한다.
        if (resetMarkers != null && request.method !in READ_METHODS && !resetMarkers.isResetAtUnknown(tokens.userId)) {
            builder.header(DATA_RESET_HEADER, resetMarkers.knownResetAt(tokens.userId)?.toString() ?: DATA_RESET_NONE)
        }
        checkAccount(tokens.userId)
        val response = chain.proceed(builder.build())
        try {
            checkAccount(tokens.userId)
        } catch (e: AccountChangedException) {
            response.close()
            throw e
        }
        return response
    }

    private fun checkAccount(owner: Id) {
        val opened = openedAccount?.invoke() ?: return
        if (opened != owner) throw AccountChangedException()
    }

    /** 오프라인과 같이 다루어 동기화는 나중에 다시 시도한다. 그때는 열린 계정의 토큰으로 보낸다. */
    class AccountChangedException : IOException("요청을 보낸 계정과 열린 계정이 다르다")

    companion object {
        const val AUTHORIZATION = "Authorization"
        const val BEARER = "Bearer "
        const val DATA_RESET_HEADER = "X-Data-Reset-At"
        const val DATA_RESET_NONE = "none"
        private val READ_METHODS = setOf("GET", "HEAD", "OPTIONS")
    }
}
