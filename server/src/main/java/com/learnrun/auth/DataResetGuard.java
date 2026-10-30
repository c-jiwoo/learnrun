package com.learnrun.auth;

import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 기록 초기화 이전 기기 상태로 만든 변경을 거절한다(001 US7, FR-036). 앱은 계정 데이터를 바꾸는 요청에 기기 DB가 기준으로 삼은 초기화 시각을 {@value
 * #HEADER} 헤더로 보낸다(초기화한 적이 없으면 {@code none}). 서버의 마지막 초기화 시각과 다르면 409 {@code DATA_RESET_STALE}이고,
 * 앱은 그 요청의 outbox 행을 다시 보내지 않고 버린다. 헤더가 없는 요청(이 기능 전 앱)은 검사하지 않고, run start는 RunSyncService가 시작
 * 시각으로 따로 막는다.
 */
@Configuration
@RequiredArgsConstructor
public class DataResetGuard implements HandlerInterceptor, WebMvcConfigurer {
  public static final String HEADER = "X-Data-Reset-At";
  public static final String NONE = "none";
  private static final Set<String> READ_METHODS = Set.of("GET", "HEAD", "OPTIONS");

  // 웹 계층만 띄우는 테스트에는 없을 수 있다.
  private final ObjectProvider<AccountSessionReader> sessions;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    // 초기화·삭제 확인(DELETE /me 포함)은 이전 상태와 관계없이 받아야 한다. /me/**는 /me에도 맞는다.
    registry
        .addInterceptor(this)
        .addPathPatterns("/api/v1/me/**")
        .excludePathPatterns(
            "/api/v1/me",
            "/api/v1/me/data-reset",
            "/api/v1/me/data-reset-challenges",
            "/api/v1/me/deletion-challenges");
  }

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (READ_METHODS.contains(request.getMethod())) return true;
    String sent = request.getHeader(HEADER);
    if (sent == null) return true;
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) return true;
    AccountSessionReader reader = sessions.getIfAvailable();
    if (reader == null) return true;
    Instant current = reader.dataResetAt(user.userId());
    if (!Objects.equals(parse(sent), current)) {
      throw new ConflictException(
          ErrorCodes.DATA_RESET_STALE,
          "기록을 초기화하기 전의 변경이라 반영하지 않았어요.",
          Map.of("dataResetAt", current == null ? NONE : current.toString()));
    }
    return true;
  }

  @Nullable
  private static Instant parse(String sent) {
    if (NONE.equals(sent)) return null;
    try {
      return Instant.parse(sent);
    } catch (DateTimeParseException e) {
      // 읽을 수 없는 값은 초기화 시각과 다르다고 본다.
      return Instant.EPOCH;
    }
  }
}
