package com.learnrun.auth;

import com.learnrun.shared.logging.AccessLogFilter;
import com.learnrun.shared.logging.UserIdHasher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.security.SecurityProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/** 로그 MDC의 userHash. salt는 환경 변수 LEARNRUN_LOG_USER_HASH_SALT로만 받는다. */
@Slf4j
@Configuration(proxyBeanMethods = false)
public class UserLogContextConfig {
  @Bean
  public UserIdHasher userIdHasher(@Value("${learnrun.logging.user-hash-salt:}") String salt) {
    if (salt.isBlank()) {
      log.warn("LEARNRUN_LOG_USER_HASH_SALT가 비어 있어요. 기동마다 바뀌는 임의 salt로 userHash를 만들어요.");
    }
    return new UserIdHasher(salt);
  }

  /** Spring Security filter chain(-100) 다음에 돌아야 인증 정보를 읽는다. */
  @Bean
  public FilterRegistrationBean<UserLogContextFilter> userLogContextFilter(UserIdHasher hasher) {
    FilterRegistrationBean<UserLogContextFilter> registration =
        new FilterRegistrationBean<>(new UserLogContextFilter(hasher));
    registration.setOrder(SecurityProperties.DEFAULT_FILTER_ORDER + 10);
    return registration;
  }

  /** TraceIdFilter 바로 안쪽, 보안 filter chain 바깥이라 401·403도 남는다(016 FR-033). */
  @Bean
  public FilterRegistrationBean<AccessLogFilter> accessLogFilter() {
    FilterRegistrationBean<AccessLogFilter> registration =
        new FilterRegistrationBean<>(new AccessLogFilter());
    registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
    return registration;
  }
}
