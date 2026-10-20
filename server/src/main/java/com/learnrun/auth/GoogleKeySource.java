package com.learnrun.auth;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

/** Google 서명 공개키 공급. 테스트는 직접 만든 RSA 키로 바꾼다. */
@FunctionalInterface
public interface GoogleKeySource {
  JWKSource<SecurityContext> jwkSource();
}
