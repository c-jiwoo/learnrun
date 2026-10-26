package com.learnrun.engagement.notification;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.engagement.notification.NotificationSettingsService.Settings;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** {@code GET·PUT /me/notification-settings}(012 contracts/openapi.yaml NotificationSettings). */
@RestController
@RequestMapping("/api/v1/me/notification-settings")
@RequiredArgsConstructor
public class NotificationSettingsController {
  private final NotificationSettingsService service;

  @GetMapping
  public Settings get(@AuthenticationPrincipal AuthenticatedUser user) {
    return service.get(user.userId());
  }

  @PutMapping
  public Settings put(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody NotificationSettingsPut body) {
    return service.save(
        user.userId(),
        body.enabled(),
        body.notificationTime(),
        body.notificationDays() == null ? List.of() : body.notificationDays(),
        body.notificationDeviceId());
  }

  public record NotificationSettingsPut(
      UUID mutationId,
      boolean enabled,
      @Nullable LocalTime notificationTime,
      @Nullable List<Integer> notificationDays,
      @Nullable UUID notificationDeviceId) {}
}
