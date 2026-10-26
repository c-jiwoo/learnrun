package com.learnrun.engagement.api;

import com.learnrun.shared.error.ValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * 012 증분 조회 cursor. 계정과 stream에 묶인 opaque 문자열이고 마지막으로 넘긴 {@code change_seq}를 담는다(001 listRuns와 같은
 * 성질). 다른 계정의 cursor나 고친 cursor는 400이다.
 */
public final class EngagementCursor {
  public static final int MAX_LIMIT = 100;
  private static final String VERSION = "e1";

  private EngagementCursor() {}

  public static long decode(UUID userId, String stream, @Nullable String cursor) {
    if (cursor == null) return 0;
    ValidationException invalid =
        new ValidationException("cursor 형식이 맞지 않아요.", Map.of("parameter", "cursor"));
    String raw;
    try {
      raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      throw invalid;
    }
    String[] parts = raw.split("\\.", -1);
    if (parts.length != 3 || !parts[0].equals(VERSION) || !parts[1].equals(tag(userId, stream))) {
      throw invalid;
    }
    try {
      long after = Long.parseLong(parts[2]);
      if (after < 0) throw invalid;
      return after;
    } catch (NumberFormatException e) {
      throw invalid;
    }
  }

  public static String encode(UUID userId, String stream, long after) {
    String raw = String.join(".", VERSION, tag(userId, stream), Long.toString(after));
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  public static void checkLimit(int limit) {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new ValidationException(
          "limit은 1부터 " + MAX_LIMIT + "까지예요.", Map.of("parameter", "limit"));
    }
  }

  private static String tag(UUID userId, String stream) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(
                  ("engagement-cursor:" + stream + ":" + userId).getBytes(StandardCharsets.UTF_8));
      StringBuilder tag = new StringBuilder();
      for (int i = 0; i < 8; i++) tag.append(String.format("%02x", digest[i]));
      return tag.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
