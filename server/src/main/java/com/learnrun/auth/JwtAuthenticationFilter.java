package com.learnrun.auth;

import com.learnrun.shared.error.ErrorCodes;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.lang.Nullable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bearer access JWT를 검증하고 계정·session 상태를 확인한다. 실패해도 여기서 응답하지 않고 사유만 남긴다. 인증이 필요한 경로면 entry point가 그
 * 사유로 401·403을 쓴다. servlet filter로 따로 등록되지 않도록 bean으로 만들지 않고 SecurityConfig에서 만든다.
 */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
  public static final String FAILURE_ATTRIBUTE = "com.learnrun.auth.failure";
  private static final String BEARER_PREFIX = "Bearer ";

  private final JwtService jwtService;
  private final AccountSessionReader sessions;

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null) {
      AuthFailure failure = authenticate(header);
      if (failure != null) {
        request.setAttribute(FAILURE_ATTRIBUTE, failure);
      }
    }
    filterChain.doFilter(request, response);
  }

  @Nullable
  private AuthFailure authenticate(String header) {
    if (!header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
      return new AuthFailure(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED);
    }
    AccessTokenClaims claims;
    try {
      claims = jwtService.verify(header.substring(BEARER_PREFIX.length()).trim());
    } catch (InvalidAccessTokenException e) {
      return new AuthFailure(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED);
    }
    return switch (sessions.status(claims)) {
      case ACTIVE -> {
        AuthenticatedUser principal = new AuthenticatedUser(claims.userId(), claims.sessionId());
        SecurityContextHolder.getContext()
            .setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        yield null;
      }
      case REVOKED -> new AuthFailure(HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED);
      case ACCOUNT_BLOCKED -> new AuthFailure(HttpStatus.FORBIDDEN, ErrorCodes.ACCOUNT_BLOCKED);
    };
  }
}
