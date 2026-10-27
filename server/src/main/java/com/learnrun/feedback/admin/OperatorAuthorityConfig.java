package com.learnrun.feedback.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.auth.AccountSessionReader;
import com.learnrun.auth.AuthFailure;
import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.auth.JwtAuthenticationFilter;
import com.learnrun.auth.JwtService;
import com.learnrun.shared.error.ErrorBody;
import com.learnrun.shared.error.ErrorResponse;
import com.learnrun.shared.web.TraceIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/** 010 운영자 경로만 보호한다. 일반 API의 001 보안 체인은 바꾸지 않고 JWT·세션 검증을 재사용한다. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OperatorProperties.class)
public class OperatorAuthorityConfig {
  @Bean
  @Order(1)
  SecurityFilterChain operatorSecurityFilterChain(
      HttpSecurity http,
      JwtService jwt,
      AccountSessionReader sessions,
      OperatorIdentity identity,
      ObjectMapper json)
      throws Exception {
    http.securityMatcher("/api/v1/admin/feedback/**")
        .csrf(AbstractHttpConfigurer::disable)
        .httpBasic(AbstractHttpConfigurer::disable)
        .formLogin(AbstractHttpConfigurer::disable)
        .logout(AbstractHttpConfigurer::disable)
        .requestCache(AbstractHttpConfigurer::disable)
        .sessionManagement(it -> it.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(it -> it.anyRequest().hasRole("OPERATOR"))
        .exceptionHandling(
            it ->
                it.authenticationEntryPoint(
                        (req, res, failure) -> {
                          AuthFailure reason =
                              req.getAttribute(JwtAuthenticationFilter.FAILURE_ATTRIBUTE)
                                      instanceof AuthFailure found
                                  ? found
                                  : new AuthFailure(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED");
                          write(json, req, res, reason.status().value(), reason.code());
                        })
                    .accessDeniedHandler(
                        (req, res, failure) -> write(json, req, res, 403, "FORBIDDEN")))
        .addFilterBefore(new JwtAuthenticationFilter(jwt, sessions), AuthorizationFilter.class)
        .addFilterAfter(new OperatorFilter(identity), JwtAuthenticationFilter.class);
    return http.build();
  }

  private static void write(
      ObjectMapper json, HttpServletRequest req, HttpServletResponse res, int status, String code)
      throws IOException {
    res.setStatus(status);
    res.setContentType(MediaType.APPLICATION_JSON_VALUE);
    res.setCharacterEncoding(StandardCharsets.UTF_8.name());
    json.writeValue(
        res.getOutputStream(),
        new ErrorResponse(
            new ErrorBody(
                code,
                status == 401 ? "로그인이 필요해요." : "운영자 경로에 접근할 수 없어요.",
                TraceIds.current(req),
                Map.of())));
  }

  private static final class OperatorFilter extends OncePerRequestFilter {
    private final OperatorIdentity identity;

    private OperatorFilter(OperatorIdentity identity) {
      this.identity = identity;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest req, HttpServletResponse res, FilterChain chain)
        throws ServletException, IOException {
      var authentication = SecurityContextHolder.getContext().getAuthentication();
      if (authentication != null
          && authentication.isAuthenticated()
          && authentication.getPrincipal() instanceof AuthenticatedUser user
          && identity.subject(user).isPresent()) {
        SecurityContextHolder.getContext()
            .setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                    user, null, List.of(new SimpleGrantedAuthority("ROLE_OPERATOR"))));
      }
      chain.doFilter(req, res);
    }
  }
}
