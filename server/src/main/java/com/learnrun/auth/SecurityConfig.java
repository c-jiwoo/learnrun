package com.learnrun.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.error.ErrorBody;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ErrorResponse;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {
  public static final String API = "/api/v1";

  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      JwtService jwtService,
      AccountSessionReader sessions,
      ObjectMapper objectMapper)
      throws Exception {
    ErrorWriter writer = new ErrorWriter(objectMapper);
    http.csrf(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .sessionManagement(it -> it.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            it ->
                // openapi에서 security: []인 경로만 연다.
                it.requestMatchers(
                        HttpMethod.POST,
                        API + "/auth/challenges",
                        API + "/auth/google",
                        API + "/auth/refresh")
                    .permitAll()
                    .requestMatchers(HttpMethod.GET, API + "/consent-documents")
                    .permitAll()
                    .requestMatchers("/error")
                    .permitAll()
                    .anyRequest()
                    .authenticated())
        .exceptionHandling(
            it ->
                it.authenticationEntryPoint(
                        (request, response, e) -> {
                          AuthFailure failure =
                              request.getAttribute(JwtAuthenticationFilter.FAILURE_ATTRIBUTE)
                                      instanceof AuthFailure found
                                  ? found
                                  : new AuthFailure(
                                      HttpStatus.UNAUTHORIZED, ErrorCodes.UNAUTHENTICATED);
                          writer.write(request, response, failure);
                        })
                    .accessDeniedHandler(
                        (request, response, e) ->
                            writer.write(
                                request,
                                response,
                                new AuthFailure(HttpStatus.FORBIDDEN, ErrorCodes.ACCOUNT_BLOCKED))))
        .addFilterBefore(
            new JwtAuthenticationFilter(jwtService, sessions), AuthorizationFilter.class);
    return http.build();
  }

  private record ErrorWriter(ObjectMapper objectMapper) {
    void write(HttpServletRequest request, HttpServletResponse response, AuthFailure failure)
        throws IOException {
      String message =
          ErrorCodes.ACCOUNT_BLOCKED.equals(failure.code()) ? "이 계정은 사용할 수 없어요." : "로그인이 필요해요.";
      response.setStatus(failure.status().value());
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      response.setCharacterEncoding(StandardCharsets.UTF_8.name());
      ErrorResponse body =
          new ErrorResponse(
              new ErrorBody(failure.code(), message, TraceIds.current(request), Map.of()));
      objectMapper.writeValue(response.getOutputStream(), body);
    }
  }
}
