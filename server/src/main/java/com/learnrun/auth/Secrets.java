package com.learnrun.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/** 비밀값 생성·해시. DB에는 SHA-256 hex만 남긴다. */
public final class Secrets {
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final int DEFAULT_TOKEN_BYTES = 32;

  private Secrets() {}

  public static String randomToken() {
    return randomToken(DEFAULT_TOKEN_BYTES);
  }

  public static String randomToken(int bytes) {
    byte[] buffer = new byte[bytes];
    RANDOM.nextBytes(buffer);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
  }

  public static String sha256Hex(String value) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException e) {
      // SHA-256은 모든 JVM이 제공한다.
      throw new IllegalStateException(e);
    }
  }
}
