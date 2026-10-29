package com.learnrun.shared.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 요청마다 응답 뒤 access 로그 한 줄을 남긴다(016 FR-033, research R14). 경로는 매칭된 route 틀만 쓰고 원문 경로·query·본문·헤더는
 * 남기지 않는다. 보안 filter chain 바깥에서 돌아 인증 실패(401)도 남고, userHash는 {@link #USER_HASH_ATTRIBUTE}로 넘겨받는다.
 */
public class AccessLogFilter extends OncePerRequestFilter {
  /** UserLogContextFilter가 채우는 request attribute. 이 filter가 돌 때는 MDC의 userHash가 이미 지워져 있다. */
  public static final String USER_HASH_ATTRIBUTE = "com.learnrun.userHash";

  public static final String UNMATCHED = "UNMATCHED";
  private static final String MDC_USER_HASH = "userHash";
  private static final Logger log = LoggerFactory.getLogger("com.learnrun.access");

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return request.getRequestURI().startsWith("/actuator");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    long started = System.nanoTime();
    int status = 0;
    try {
      filterChain.doFilter(request, response);
      status = response.getStatus();
    } catch (IOException | ServletException | RuntimeException e) {
      status = HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
      throw e;
    } finally {
      write(request, status, (System.nanoTime() - started) / 1_000_000);
    }
  }

  private void write(HttpServletRequest request, int status, long durationMs) {
    String route =
        request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String p
            ? p
            : UNMATCHED;
    boolean putHash =
        request.getAttribute(USER_HASH_ATTRIBUTE) instanceof String
            && MDC.get(MDC_USER_HASH) == null;
    if (putHash) {
      MDC.put(MDC_USER_HASH, (String) request.getAttribute(USER_HASH_ATTRIBUTE));
    }
    try {
      log.atInfo()
          .addKeyValue("method", request.getMethod())
          .addKeyValue("route", route)
          .addKeyValue("status", status)
          .addKeyValue("durationMs", durationMs)
          .log("{} {} {} {}ms", request.getMethod(), route, status, durationMs);
    } finally {
      if (putHash) {
        MDC.remove(MDC_USER_HASH);
      }
    }
  }
}
