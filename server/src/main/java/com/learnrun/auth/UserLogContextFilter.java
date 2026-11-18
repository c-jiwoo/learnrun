package com.learnrun.auth;

import com.learnrun.shared.logging.AccessLogFilter;
import com.learnrun.shared.logging.UserIdHasher;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 인증된 요청이면 로그 MDC에 {@code userHash}(userId의 HMAC 앞 16자)를 넣는다. userId 원문은 넣지 않는다. Spring Security
 * filter chain 다음에 돌아서(순서는 UserLogContextConfig) JwtAuthenticationFilter가 채운 인증 정보를 읽는다. 인증 filter
 * 안에서 남는 로그에는 userHash가 없다. access 로그용으로 같은 값을 request attribute에도 둔다.
 */
public class UserLogContextFilter extends OncePerRequestFilter {
  public static final String MDC_KEY = "userHash";

  private final UserIdHasher hasher;

  public UserLogContextFilter(UserIdHasher hasher) {
    this.hasher = hasher;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null
        || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
      filterChain.doFilter(request, response);
      return;
    }
    String userHash = hasher.hash(user.userId());
    MDC.put(MDC_KEY, userHash);
    request.setAttribute(AccessLogFilter.USER_HASH_ATTRIBUTE, userHash);
    try {
      filterChain.doFilter(request, response);
    } finally {
      MDC.remove(MDC_KEY);
    }
  }
}
