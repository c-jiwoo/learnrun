package com.learnrun.shared.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 요청마다 requestId를 정해 로그 MDC, 응답 헤더 {@code X-Request-Id}, 오류 응답 traceId에 같은 값을 쓴다. 들어온 {@code
 * X-Request-Id}가 형식에 맞으면 그 값을 쓰고, 아니면 새로 만든다. 보안 filter보다 먼저 돈다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {
  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String traceId = TraceIds.current(request);
    response.setHeader(TraceIds.HEADER, traceId);
    MDC.put(TraceIds.MDC_KEY, traceId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.remove(TraceIds.MDC_KEY);
    }
  }
}
