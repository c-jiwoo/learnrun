package com.learnrun.auth;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Google 로그인 설정.
 *
 * @param clientIds 앱의 OAuth client id 목록. ID token aud가 이 중 하나여야 한다.
 */
@ConfigurationProperties("learnrun.google")
public record GoogleProperties(@DefaultValue List<String> clientIds) {
  public GoogleProperties {
    clientIds = List.copyOf(clientIds);
  }
}
