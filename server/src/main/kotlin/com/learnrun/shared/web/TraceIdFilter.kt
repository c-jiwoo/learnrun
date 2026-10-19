package com.learnrun.shared.web

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.MDC
import org.springframework.core.Ordered
import org.springframework.core.annotation.Order
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import java.util.UUID

/** 요청마다 traceId를 만들어 로그 MDC와 오류 응답에 같은 값을 쓴다. 보안 filter보다 먼저 돈다. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
class TraceIdFilter : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val traceId = TraceIds.current(request)
        MDC.put(TraceIds.MDC_KEY, traceId)
        try {
            filterChain.doFilter(request, response)
        } finally {
            MDC.remove(TraceIds.MDC_KEY)
        }
    }
}

object TraceIds {
    const val MDC_KEY = "traceId"
    private const val ATTRIBUTE = "com.learnrun.traceId"

    fun current(request: HttpServletRequest): String =
        request.getAttribute(ATTRIBUTE) as? String
            ?: newId().also { request.setAttribute(ATTRIBUTE, it) }

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "")
}
