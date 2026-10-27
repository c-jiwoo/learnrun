package com.learnrun.app.simulator.server

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * 로컬 서버 접근 제한(web-protocol 1절). 접근 제한의 핵심은 기기 loopback 바인딩과 USB adb forward이고,
 * 토큰은 같은 PC의 다른 웹 페이지가 실수로 접속하는 것을 막는다.
 *
 * - 서버를 켤 때 128비트 난수 토큰을 만들어 앱 화면에 보인다. 브라우저가 토큰을 내면 세션 키를 하나 준다.
 * - 세션은 하나뿐이다. 새 세션을 열면 이전 세션 키는 바로 무효가 되고 [onSessionReplaced]로 이전 소켓을 닫게 한다.
 * - [revoke]하면 토큰과 세션 키를 모두 버린다. 서버 끄기·앱 종료 때 부른다.
 * - Host는 127.0.0.1·localhost의 서버 포트만, Origin은 그에 맞는 http origin만 받는다.
 * 토큰·세션 키는 로그에 남기지 않는다.
 */
class SimulatorAccess(
    private val port: () -> Int,
    private val random: SecureRandom = SecureRandom(),
    private val onSessionReplaced: () -> Unit = {},
) {
    private val lock = Any()
    private var token: String? = null
    private var sessionKey: String? = null

    /** 새 토큰을 만든다. 이전 토큰·세션은 버린다. */
    fun issueToken(): String =
        synchronized(lock) {
            val replaced = sessionKey != null
            sessionKey = null
            token = randomKey()
            if (replaced) onSessionReplaced()
            token!!
        }

    /** 토큰이 맞으면 새 세션 키를 준다. 이전 세션은 닫는다. 틀리거나 서버가 꺼졌으면 null이다. */
    fun openSession(candidate: String?): String? {
        val key =
            synchronized(lock) {
                val current = token ?: return null
                if (candidate == null || !constantTimeEquals(current, candidate)) return null
                val replaced = sessionKey != null
                sessionKey = randomKey()
                replaced to sessionKey!!
            }
        if (key.first) onSessionReplaced()
        return key.second
    }

    fun isValidSession(candidate: String?): Boolean =
        synchronized(lock) {
            val current = sessionKey ?: return false
            candidate != null && constantTimeEquals(current, candidate)
        }

    /** `Authorization: Bearer <세션 키>`. 세션 키는 URL query에 넣지 않는다. */
    fun isAuthorized(authorizationHeader: String?): Boolean {
        if (authorizationHeader == null || !authorizationHeader.startsWith(BEARER)) return false
        return isValidSession(authorizationHeader.removePrefix(BEARER))
    }

    fun revoke() {
        val replaced =
            synchronized(lock) {
                val had = sessionKey != null
                token = null
                sessionKey = null
                had
            }
        if (replaced) onSessionReplaced()
    }

    val active: Boolean get() = synchronized(lock) { token != null }

    /** Host 헤더는 이 서버의 loopback 주소만 받는다. */
    fun isAllowedHost(host: String?): Boolean = host != null && host in allowedHosts()

    /** Origin이 없으면(브라우저 밖 요청) 받는다. 있으면 허용한 Host의 http origin이어야 한다. CORS wildcard는 열지 않는다. */
    fun isAllowedOrigin(origin: String?): Boolean = origin == null || origin in allowedHosts().map { "http://$it" }

    private fun allowedHosts(): Set<String> = setOf("127.0.0.1:${port()}", "localhost:${port()}")

    private fun randomKey(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(KEY_BYTES).also(random::nextBytes))

    private fun constantTimeEquals(
        a: String,
        b: String,
    ): Boolean = MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

    companion object {
        /** 128비트 이상. 32바이트(256비트)를 쓴다. */
        const val KEY_BYTES = 32
        private const val BEARER = "Bearer "
    }
}
