package com.learnrun.run;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 미종료 run 만료 설정(T179). 실행 주기는 {@code learnrun.run-expiry.cron}(기본 매시 정각, UTC)이다.
 *
 * @param after 시작 뒤 이 시간이 지나도 종료 tracking이 없으면 만료로 표시한다.
 */
@ConfigurationProperties("learnrun.run-expiry")
public record RunExpiryProperties(@DefaultValue("24h") Duration after) {
  public RunExpiryProperties {
    if (after == null || after.isNegative() || after.isZero()) {
      throw new IllegalArgumentException("learnrun.run-expiry.after must be > 0");
    }
  }
}
