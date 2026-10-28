package com.learnrun.admin.dashboard;

import com.learnrun.admin.auth.AdminSecurityConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** contracts/openapi.yaml getDashboard. 집계 숫자만 보이므로 감사 로그에 남기지 않는다. */
@RestController
@RequestMapping(AdminSecurityConfig.ADMIN_API)
@RequiredArgsConstructor
public class DashboardController {
  private final AdminDashboardService dashboard;

  @GetMapping("/dashboard")
  public DashboardView dashboard() {
    return dashboard.dashboard();
  }
}
