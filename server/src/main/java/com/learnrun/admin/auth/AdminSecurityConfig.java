package com.learnrun.admin.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.auth.SecurityConfig;
import com.learnrun.shared.error.ErrorBody;
import com.learnrun.shared.error.ErrorResponse;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/**
 * 운영자 API({@code /api/v1/admin/**}) 전용 보안 chain(016 research R2). 앱 chain({@link SecurityConfig})보다
 * 먼저 이 경로를 잡으므로 앱 access token은 여기서 쓰이지 않는다. 로그인 말고는 모두 {@code ROLE_OPERATOR}가 필요하다.
 */
@Configuration(proxyBeanMethods = false)
public class AdminSecurityConfig {
  public static final String ADMIN_API = SecurityConfig.API + "/admin";

  @Bean
  @Order(1)
  public SecurityFilterChain adminSecurityFilterChain(
      HttpSecurity http, OperatorSessionService sessions, ObjectMapper objectMapper)
      throws Exception {
    http.securityMatcher(ADMIN_API + "/**")
        .csrf(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .sessionManagement(it -> it.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            it ->
                it.requestMatchers(HttpMethod.POST, ADMIN_API + "/auth/tailnet")
                    .permitAll()
                    .anyRequest()
                    .hasRole(OperatorAuthenticationFilter.ROLE))
        .exceptionHandling(
            it ->
                it.authenticationEntryPoint(
                        (request, response, e) -> unauthenticated(objectMapper, request, response))
                    .accessDeniedHandler(
                        (request, response, e) -> unauthenticated(objectMapper, request, response)))
        .addFilterBefore(new OperatorAuthenticationFilter(sessions), AuthorizationFilter.class);
    return http.build();
  }

  private static void unauthenticated(
      ObjectMapper objectMapper, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    response.setStatus(HttpStatus.UNAUTHORIZED.value());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    objectMapper.writeValue(
        response.getOutputStream(),
        new ErrorResponse(
            new ErrorBody(
                AdminErrorCodes.OPERATOR_UNAUTHENTICATED,
                "운영자 로그인이 필요해요.",
                TraceIds.current(request),
                Map.of())));
  }
}
