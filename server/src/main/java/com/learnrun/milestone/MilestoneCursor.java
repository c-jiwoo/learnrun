package com.learnrun.milestone;

import com.learnrun.shared.error.ValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;

/** 001 RunQueryService와 같은 계정별 조회 상한 cursor. 변경 이력을 보관하므로 현재는 만료시키지 않는다. */
record MilestoneCursor(long after, @Nullable Long upper) {
  String encode(UUID userId) {
    String raw = "m1." + tag(userId) + "." + after + "." + (upper == null ? "" : upper);
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  static MilestoneCursor decode(UUID userId, @Nullable String cursor) {
    if (cursor == null) return new MilestoneCursor(0, null);
    try {
      String[] parts =
          new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8)
              .split("\\.", -1);
      if (parts.length != 4 || !parts[0].equals("m1") || !parts[1].equals(tag(userId)))
        throw new IllegalArgumentException();
      long after = Long.parseLong(parts[2]);
      Long upper = parts[3].isEmpty() ? null : Long.valueOf(parts[3]);
      if (after < 0 || (upper != null && upper < after)) throw new IllegalArgumentException();
      return new MilestoneCursor(after, upper);
    } catch (IllegalArgumentException e) {
      throw new ValidationException("cursor 형식이 맞지 않아요.", Map.of("parameter", "cursor"));
    }
  }

  @SneakyThrows
  private static String tag(UUID userId) {
    byte[] digest =
        MessageDigest.getInstance("SHA-256")
            .digest(("distance-milestones-cursor:" + userId).getBytes(StandardCharsets.UTF_8));
    return HexFormat.of().formatHex(digest, 0, 8);
  }
}
