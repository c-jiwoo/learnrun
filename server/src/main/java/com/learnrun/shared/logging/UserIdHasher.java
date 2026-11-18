package com.learnrun.shared.logging;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 로그에 userId 원문 대신 남길 값. 서버 비밀 salt로 HMAC-SHA256을 내고 앞 16자(hex)만 쓴다. salt를 모르면 로그만으로 사용자를 되찾을 수 없고,
 * 같은 salt 안에서는 한 사용자의 요청을 묶어 볼 수 있다.
 *
 * <p>salt가 비어 있으면 기동마다 바뀌는 임의 salt를 쓴다. 재시작하면 같은 사용자도 해시가 바뀐다.
 */
public final class UserIdHasher {
  private static final String ALGORITHM = "HmacSHA256";
  private static final int LENGTH = 16;

  private final SecretKeySpec key;
  private final boolean stable;

  public UserIdHasher(String salt) {
    byte[] bytes;
    if (salt == null || salt.isBlank()) {
      bytes = new byte[32];
      new SecureRandom().nextBytes(bytes);
    } else {
      bytes = salt.getBytes(StandardCharsets.UTF_8);
    }
    this.key = new SecretKeySpec(bytes, ALGORITHM);
    this.stable = salt != null && !salt.isBlank();
  }

  /** salt가 설정돼 재시작해도 같은 사용자의 해시가 같으면 true. */
  public boolean isStable() {
    return stable;
  }

  public String hash(UUID userId) {
    try {
      Mac mac = Mac.getInstance(ALGORITHM);
      mac.init(key);
      byte[] digest = mac.doFinal(userId.toString().getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest).substring(0, LENGTH);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256을 쓸 수 없다", e);
    }
  }
}
