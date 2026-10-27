package com.learnrun.friends.push;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.shared.json.Required;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * FCM token 등록·삭제(T064, contracts/openapi.yaml {@code /me/push-devices/{deviceId}}). 응답에 token을
 * 돌려주지 않는다.
 */
@RestController
@RequestMapping("/api/v1/me/push-devices")
@RequiredArgsConstructor
public class PushDeviceController {
  private final PushDeviceService devices;

  @PutMapping("/{deviceId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void put(
      @AuthenticationPrincipal AuthenticatedUser user,
      @PathVariable("deviceId") UUID deviceId,
      @RequestBody PushDevicePut body) {
    devices.register(user.userId(), deviceId, body.fcmToken(), body.platform(), body.appVersion());
  }

  @DeleteMapping("/{deviceId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(
      @AuthenticationPrincipal AuthenticatedUser user, @PathVariable("deviceId") UUID deviceId) {
    devices.unregister(user.userId(), deviceId);
  }

  public record PushDevicePut(
      @Required String fcmToken, @Required String platform, @Required String appVersion) {
    @Override
    public String toString() {
      return "PushDevicePut[fcmToken=***, platform="
          + platform
          + ", appVersion="
          + appVersion
          + "]";
    }
  }
}
