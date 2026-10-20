package com.learnrun.auth;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.proc.SecurityContext;
import java.net.MalformedURLException;
import java.net.URI;
import org.springframework.stereotype.Component;

/** Google JWKS endpoint에서 공개키를 받아 캐시한다. 첫 검증 때 처음 호출한다. */
@Component
public class GoogleJwksKeySource implements GoogleKeySource {
  public static final String JWKS_URL = "https://www.googleapis.com/oauth2/v3/certs";

  private volatile JWKSource<SecurityContext> source;

  @Override
  public JWKSource<SecurityContext> jwkSource() {
    JWKSource<SecurityContext> current = source;
    if (current == null) {
      synchronized (this) {
        current = source;
        if (current == null) {
          current = build();
          source = current;
        }
      }
    }
    return current;
  }

  private static JWKSource<SecurityContext> build() {
    try {
      return JWKSourceBuilder.<SecurityContext>create(URI.create(JWKS_URL).toURL())
          .retrying(true)
          .build();
    } catch (MalformedURLException e) {
      // 고정 URL이라 일어나지 않는다.
      throw new IllegalStateException(e);
    }
  }
}
