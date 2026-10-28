package com.learnrun.friends.push;

import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ErrorCodes;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * FCM token 등록·삭제(T064, data-model 10절). 같은 token이 다른 계정에 있으면 그 행을 지운다(같은 기기에서 계정을 바꿔 로그인한 경우).
 * token 원문은 응답·로그에 남기지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PushDeviceService {
  static final int MAX_TOKEN_LENGTH = 4096;
  static final int MAX_APP_VERSION_LENGTH = 64;

  private final JdbcTemplate jdbc;
  private final Clock clock;

  /** 받는 사람 기기 하나. */
  public record PushDevice(UUID userId, UUID deviceId, String fcmToken) {
    @Override
    public String toString() {
      return "PushDevice[userId=" + userId + ", deviceId=" + deviceId + ", fcmToken=***]";
    }
  }

  @Transactional
  public void register(
      UUID userId, UUID deviceId, String fcmToken, String platform, String appVersion) {
    if (fcmToken.isEmpty() || fcmToken.length() > MAX_TOKEN_LENGTH) {
      throw invalid("fcmToken");
    }
    if (!"ANDROID".equals(platform)) {
      throw invalid("platform");
    }
    if (appVersion.length() > MAX_APP_VERSION_LENGTH) {
      throw invalid("appVersion");
    }
    var now = clock.instant().atOffset(ZoneOffset.UTC);
    int moved =
        jdbc.update(
            "DELETE FROM push_devices WHERE fcm_token = ? AND NOT (user_id = ? AND device_id = ?)",
            fcmToken,
            userId,
            deviceId);
    jdbc.update(
        """
        INSERT INTO push_devices (user_id, device_id, platform, fcm_token, app_version, registered_at, last_seen_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (user_id, device_id) DO UPDATE
            SET platform = EXCLUDED.platform, fcm_token = EXCLUDED.fcm_token,
                app_version = EXCLUDED.app_version, last_seen_at = EXCLUDED.last_seen_at""",
        userId,
        deviceId,
        platform,
        fcmToken,
        appVersion,
        now,
        now);
    log.info("push device registered moved={}", moved);
  }

  /** 로그아웃. 없어도 성공이다. */
  @Transactional
  public void unregister(UUID userId, UUID deviceId) {
    jdbc.update("DELETE FROM push_devices WHERE user_id = ? AND device_id = ?", userId, deviceId);
  }

  /** 받는 사람의 모든 기기. 한 사람이 기기 여러 대면 기기마다 보낸다. */
  public List<PushDevice> devicesOf(UUID userId) {
    return jdbc.query(
        "SELECT user_id, device_id, fcm_token FROM push_devices WHERE user_id = ? ORDER BY device_id",
        (rs, rowNum) ->
            new PushDevice(
                rs.getObject("user_id", UUID.class),
                rs.getObject("device_id", UUID.class),
                rs.getString("fcm_token")),
        userId);
  }

  /** FCM이 token을 무효라고 답했다. 그 사이 다른 token으로 바뀌었으면 지우지 않는다. */
  public void forget(PushDevice device) {
    jdbc.update(
        "DELETE FROM push_devices WHERE user_id = ? AND device_id = ? AND fcm_token = ?",
        device.userId(),
        device.deviceId(),
        device.fcmToken());
  }

  private static ApiException invalid(String field) {
    return new ApiException(
        HttpStatus.BAD_REQUEST,
        ErrorCodes.VALIDATION_FAILED,
        "요청 값 형식이 맞지 않아요.",
        Map.of("field", field));
  }
}
