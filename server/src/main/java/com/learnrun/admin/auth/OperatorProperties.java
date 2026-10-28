package com.learnrun.admin.auth;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code learnrun.operator.*} 설정(016 research R2).
 *
 * @param logins 운영자로 인정할 tailnet 로그인 이메일 목록. 소문자로 바꾸고 빈 값은 버린다. 비어 있으면 아무도 운영자가 아니다.
 * @param webSecret 어드민 웹 서버만 아는 공유 비밀값. 비어 있으면 운영자 로그인을 모두 거절한다.
 * @param sessionTtl 운영자 세션·JWT 유효 시간(spec FR-004).
 */
@ConfigurationProperties("learnrun.operator")
public record OperatorProperties(
    @DefaultValue List<String> logins,
    @DefaultValue("") String webSecret,
    @DefaultValue("8h") Duration sessionTtl) {

  public OperatorProperties {
    logins =
        logins.stream().map(OperatorProperties::normalize).filter(it -> !it.isEmpty()).toList();
    webSecret = webSecret.strip();
    if (sessionTtl.isNegative() || sessionTtl.isZero()) {
      throw new IllegalArgumentException("learnrun.operator.session-ttl은 0보다 커야 한다: " + sessionTtl);
    }
  }

  /** tailnet 로그인 이메일 비교용 형태. 대소문자를 무시한다. */
  public static String normalize(String login) {
    return login.strip().toLowerCase(Locale.ROOT);
  }

  @Override
  public String toString() {
    return "OperatorProperties(logins="
        + logins
        + ", webSecret=***, sessionTtl="
        + sessionTtl
        + ")";
  }
}
