package com.learnrun.profile.avatar;

import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeLogService;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 프로필 사진(019 FR-019·FR-021, research R12). 사진은 본인만 보고 쓴다(친구 기능 제거, 팀 결정 2026-11-13).
 *
 * <ul>
 *   <li>앱이 기기에서 정사각형 512px JPEG로 줄여 올린다. 서버는 JPEG 시작 표식과 크기(512KB)만 확인한다.
 *   <li>사진을 바꾸거나 지우면 프로필 revision을 올리고 change log에 PROFILE을 남겨, 같은 계정의 다른 기기가 프로필을 다시 받아 새 사진 주소를
 *       알게 한다.
 *   <li>사진 주소는 {@code /api/v1/me/avatar?v={etag}}다. 사진이 바뀌면 주소가 바뀌어 앱 캐시가 풀린다.
 * </ul>
 */
@Service
@RequiredArgsConstructor
public class AvatarService {
  public static final String CONTENT_TYPE = "image/jpeg";
  public static final int MAX_BYTES = 512 * 1024;
  public static final String TOO_LARGE = "AVATAR_TOO_LARGE";
  public static final String WRONG_TYPE = "AVATAR_TYPE";
  private static final String PATH = "/api/v1/me/avatar";
  private static final int ETAG_LENGTH = 16;

  private final JdbcTemplate jdbc;
  private final ChangeLogService changeLog;
  private final Clock clock;

  /** 사진 주소. 사진이 없으면 null이다. */
  @Nullable
  public static String url(@Nullable String etag) {
    return etag == null ? null : PATH + "?v=" + etag;
  }

  @Transactional(readOnly = true)
  public Optional<Avatar> find(UUID userId) {
    return jdbc
        .query(
            "SELECT bytes, etag FROM user_avatars WHERE user_id = ?",
            (rs, rowNum) -> new Avatar(rs.getBytes("bytes"), rs.getString("etag")),
            userId)
        .stream()
        .findFirst();
  }

  /** 사진을 저장하고 새 주소를 돌려준다. 같은 사진을 다시 올리면 revision을 올리지 않는다. */
  @Transactional
  public String put(UUID userId, byte[] bytes) {
    if (bytes.length > MAX_BYTES) throw tooLarge();
    if (!isJpeg(bytes)) throw wrongType();
    String etag = etag(bytes);
    List<String> current =
        jdbc.queryForList("SELECT etag FROM user_avatars WHERE user_id = ?", String.class, userId);
    if (current.contains(etag)) return Objects.requireNonNull(url(etag));
    OffsetDateTime now = now();
    jdbc.update(
        """
        INSERT INTO user_avatars (user_id, content_type, bytes, etag, updated_at)
        VALUES (?, ?, ?, ?, ?)
        ON CONFLICT (user_id) DO UPDATE
        SET content_type = EXCLUDED.content_type, bytes = EXCLUDED.bytes, etag = EXCLUDED.etag,
            updated_at = EXCLUDED.updated_at
        """,
        userId,
        CONTENT_TYPE,
        bytes,
        etag,
        now);
    touchProfile(userId, now);
    return Objects.requireNonNull(url(etag));
  }

  /** 사진을 지운다. 없으면 아무것도 바꾸지 않는다. */
  @Transactional
  public void delete(UUID userId) {
    if (jdbc.update("DELETE FROM user_avatars WHERE user_id = ?", userId) > 0) {
      touchProfile(userId, now());
    }
  }

  private void touchProfile(UUID userId, OffsetDateTime now) {
    Long revision =
        jdbc.queryForObject(
            """
            UPDATE user_profiles SET revision = revision + 1, updated_at = ?
            WHERE user_id = ? RETURNING revision
            """,
            Long.class,
            now,
            userId);
    changeLog.append(
        userId,
        ChangeEntityType.PROFILE,
        userId,
        Objects.requireNonNull(revision),
        now.toInstant());
  }

  private OffsetDateTime now() {
    return clock.instant().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC);
  }

  // JPEG는 FF D8 FF로 시작한다. 내용 전체를 해석하지는 않는다.
  private static boolean isJpeg(byte[] bytes) {
    return bytes.length >= 3
        && (bytes[0] & 0xFF) == 0xFF
        && (bytes[1] & 0xFF) == 0xD8
        && (bytes[2] & 0xFF) == 0xFF;
  }

  static String etag(byte[] bytes) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
      return HexFormat.of().formatHex(digest).substring(0, ETAG_LENGTH);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  public static ApiException tooLarge() {
    return new ApiException(
        HttpStatus.PAYLOAD_TOO_LARGE, TOO_LARGE, "사진은 512KB 이하 JPEG로 줄여 올려 주세요.");
  }

  public static ApiException wrongType() {
    return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, WRONG_TYPE, "사진은 JPEG로만 올릴 수 있어요.");
  }

  public record Avatar(byte[] bytes, String etag) {}
}
