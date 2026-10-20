package com.learnrun.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param signingKey HS256 서명 키. UTF-8 32바이트 이상. 환경 변수 LEARNRUN_JWT_SIGNING_KEY로만 받는다.
 */
@ConfigurationProperties("learnrun.jwt")
public record JwtProperties(String signingKey) {}
