package com.learnrun.admin.system;

import com.learnrun.admin.AdminProperties;
import com.learnrun.admin.auth.AdminSecurityConfig;
import java.time.Clock;
import java.time.Instant;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** contracts/openapi.yaml getSystemInfo(spec FR-020). 배포 커밋은 이미지 빌드 때 들어간다(research R9). */
@RestController
@RequestMapping(AdminSecurityConfig.ADMIN_API)
public class SystemInfoController {
  private final AdminProperties properties;
  private final Clock clock;
  private volatile Instant startedAt;

  public SystemInfoController(AdminProperties properties, Clock clock) {
    this.properties = properties;
    this.clock = clock;
    this.startedAt = clock.instant();
  }

  @EventListener(ApplicationReadyEvent.class)
  void ready() {
    startedAt = clock.instant();
  }

  public record SystemInfo(
      String buildCommit, Instant startedAt, String grafanaUrl, String jenkinsUrl) {}

  @GetMapping("/system")
  public SystemInfo system() {
    return new SystemInfo(
        properties.buildCommit(), startedAt, properties.grafanaUrl(), properties.jenkinsUrl());
  }
}
