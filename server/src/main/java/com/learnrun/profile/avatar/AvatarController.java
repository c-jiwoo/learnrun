package com.learnrun.profile.avatar;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ErrorCodes;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code PUT·DELETE·GET /me/avatar}(001 계약 1.8.0, 019 FR-019). 본문은 multipart가 아니라 JPEG 바이트 그대로다. 크기
 * 한도는 서버 전체 설정이 아니라 여기서 512KB까지만 읽어 지킨다.
 */
@RestController
@RequestMapping("/api/v1/me/avatar")
@RequiredArgsConstructor
public class AvatarController {
  private static final CacheControl CACHE = CacheControl.maxAge(Duration.ofDays(1)).cachePrivate();

  private final AvatarService avatars;

  @PutMapping
  public Map<String, String> put(
      @AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request)
      throws IOException {
    if (!isJpeg(request.getContentType())) throw AvatarService.wrongType();
    if (request.getContentLengthLong() > AvatarService.MAX_BYTES) throw AvatarService.tooLarge();
    // 길이를 알리지 않은 본문도 한도보다 한 바이트만 더 읽고 멈춘다. 넘으면 서비스가 413을 낸다.
    byte[] bytes = request.getInputStream().readNBytes(AvatarService.MAX_BYTES + 1);
    return Map.of("avatarUrl", avatars.put(user.userId(), bytes));
  }

  // 깨진 Content-Type(foo, image/jpeg;;= 등)은 파싱 예외 대신 415 AVATAR_TYPE으로 돌려준다.
  private static boolean isJpeg(@Nullable String type) {
    if (type == null) return false;
    try {
      return MediaType.IMAGE_JPEG.isCompatibleWith(MediaType.parseMediaType(type));
    } catch (InvalidMediaTypeException e) {
      return false;
    }
  }

  @DeleteMapping
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@AuthenticationPrincipal AuthenticatedUser user) {
    avatars.delete(user.userId());
  }

  @GetMapping
  public ResponseEntity<byte[]> get(
      @AuthenticationPrincipal AuthenticatedUser user,
      @Nullable @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false)
          String ifNoneMatch) {
    return avatars
        .find(user.userId())
        .map(
            avatar -> {
              String etag = "\"" + avatar.etag() + "\"";
              if (etag.equals(ifNoneMatch)) {
                return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(CACHE)
                    .<byte[]>build();
              }
              return ResponseEntity.ok()
                  .eTag(etag)
                  .cacheControl(CACHE)
                  .contentType(MediaType.IMAGE_JPEG)
                  .body(avatar.bytes());
            })
        .orElseThrow(
            () -> new ApiException(HttpStatus.NOT_FOUND, ErrorCodes.NOT_FOUND, "프로필 사진이 없어요."));
  }
}
