package com.learnrun.admin.auth;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code learnrun.operator.*} 설정(016 research R2, 010 research R11).
 *
 * @param subjects 운영자로 인정할 Google subject(sub) 목록. 비어 있으면 아무도 운영자가 아니다. 빈 값은 버린다.
 * @param sessionTtl 운영자 세션·JWT 유효 시간(spec FR-004).
 */
@ConfigurationProperties("learnrun.operator")
public record OperatorProperties(
    @DefaultValue List<String> subjects, @DefaultValue("8h") Duration sessionTtl) {

  public OperatorProperties {
    subjects = subjects.stream().map(String::strip).filter(it -> !it.isEmpty()).toList();
    if (sessionTtl.isNegative() || sessionTtl.isZero()) {
      throw new IllegalArgumentException("learnrun.operator.session-ttl은 0보다 커야 한다: " + sessionTtl);
    }
  }
}
