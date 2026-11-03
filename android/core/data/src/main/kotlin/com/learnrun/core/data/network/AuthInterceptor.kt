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
 *
 * 응답 뒤 확인은 변경 요청(POST·PUT·PATCH·DELETE)에도 한다. 변경 응답도 열린 계정 DB에 저장되기 때문이다(동기화 결과 revision, 알림 설정 등).
 * 서버가 이미 반영한 변경의 응답을 버리면 클라이언트는 실패로 보고 그 계정 outbox에 남겨 다음에 그 계정 토큰으로 다시 보낸다.
 * 다시 보내도 안전한 것은 서버 멱등성 덕분이다: outbox 동기화는 `mutationId`(MutationLedger)·upsert·큰 값 병합·revision 충돌(409) 뒤 다시 받기로 처리한다.
 * 계정 삭제·기록 초기화는 계정 전환과 같은 잠금(AuthRepositoryImpl.mutex) 안에서 보내므로 요청 도중 계정이 바뀌지 않는다.
 * outbox 밖에서 화면 없이 나가는 변경 요청도 다시 보내도 안전하다: 피드백 보강(`POST /me/runs/{id}/feedback`)은 runId당 하나만 만들고,
 * 푸시 기기 등록은 PUT이다. 친구 요청·수락·차단처럼 사용자가 누르는 요청은 설정의 로그아웃·다시 로그인과 겹치지 않고,
 * 겹쳐도 다시 누르면 서버가 409(이미 보냄 등)로 알려 준다.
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
