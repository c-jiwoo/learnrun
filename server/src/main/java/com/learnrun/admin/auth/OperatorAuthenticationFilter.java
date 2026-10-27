package com.learnrun.admin.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 운영자 Bearer 토큰을 확인해 {@code ROLE_OPERATOR}를 붙인다. 실패해도 여기서 응답하지 않고, 인증이 필요한 경로면 entry point가 401을
 * 쓴다. servlet filter로 따로 등록되지 않도록 bean으로 만들지 않고 {@link AdminSecurityConfig}에서 만든다.
 */
@RequiredArgsConstructor
public class OperatorAuthenticationFilter extends OncePerRequestFilter {
  public static final String ROLE = "OPERATOR";
  private static final String BEARER_PREFIX = "Bearer ";

  private final OperatorSessionService sessions;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null && header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
      sessions
          .authenticate(header.substring(BEARER_PREFIX.length()).trim())
          .ifPresent(
              operator ->
                  SecurityContextHolder.getContext()
                      .setAuthentication(
                          UsernamePasswordAuthenticationToken.authenticated(
                              operator,
                              null,
                              List.of(new SimpleGrantedAuthority("ROLE_" + ROLE)))));
    }
    filterChain.doFilter(request, response);
  }
}
