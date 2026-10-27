package com.learnrun.feedback.admin;

import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 서버 관리자가 지정한 Google subject 허용 목록. 비어 있으면 운영자 권한을 아무에게도 주지 않는다. */
@ConfigurationProperties("operator")
public record OperatorProperties(Set<String> subjects) {
  public OperatorProperties {
    subjects = subjects == null ? Set.of() : Set.copyOf(subjects);
  }
}
