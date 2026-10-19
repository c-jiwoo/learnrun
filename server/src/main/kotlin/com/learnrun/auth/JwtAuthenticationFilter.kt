package com.learnrun.auth

import com.learnrun.shared.error.ErrorCodes
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

data class AuthFailure(
    val status: HttpStatus,
    val code: String,
)

/**
 * Bearer access JWT를 검증하고 계정·session 상태를 확인한다.
 * 실패해도 여기서 응답하지 않고 사유만 남긴다. 인증이 필요한 경로면 entry point가 그 사유로 401·403을 쓴다.
 * servlet filter로 따로 등록되지 않도록 bean으로 만들지 않고 SecurityConfig에서 만든다.
 */
class JwtAuthenticationFilter(
    private val jwtService: JwtService,
    private val sessions: AccountSessionReader,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION)
        if (header != null) {
            authenticate(header)?.let { request.setAttribute(FAILURE_ATTRIBUTE, it) }
        }
        filterChain.doFilter(request, response)
    }

    private fun authenticate(header: String): AuthFailure? {
        if (!header.startsWith(BEARER_PREFIX, ignoreCase = true)) {
            return AuthFailure(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED)
        }
        val claims =
            try {
                jwtService.verify(header.substring(BEARER_PREFIX.length).trim())
            } catch (e: InvalidAccessTokenException) {
                return AuthFailure(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED)
            }
        return when (sessions.status(claims)) {
            SessionStatus.ACTIVE -> {
                val principal = AuthenticatedUser(claims.userId, claims.sessionId)
                SecurityContextHolder.getContext().authentication =
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, emptyList())
                null
            }

            SessionStatus.REVOKED -> {
                AuthFailure(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED)
            }

            SessionStatus.ACCOUNT_BLOCKED -> {
                AuthFailure(HttpStatus.FORBIDDEN, ErrorCodes.ACCOUNT_BLOCKED)
            }
        }
    }

    companion object {
        const val FAILURE_ATTRIBUTE = "com.learnrun.auth.failure"
        private const val BEARER_PREFIX = "Bearer "
    }
}
