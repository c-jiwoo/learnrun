package com.learnrun.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 016 T024: 지표는 관리 포트에만 있고, 요청 지표에 유저 ID가 들어가지 않으며, 로그 줄에 traceId가 붙는다(research R9). */
// 테스트는 기본으로 지표 export를 끄므로 다시 켠다.
@AutoConfigureObservability(tracing = false)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
@Import(ManagementEndpointTest.PathVariableEndpoint.class)
class ManagementEndpointTest {
  private static final Logger log = LoggerFactory.getLogger(ManagementEndpointTest.class);
  private static final HttpClient http = HttpClient.newHttpClient();

  private static final class Database {
    static final DriverManagerDataSource INSTANCE =
        (DriverManagerDataSource) EmbeddedPostgresSupport.newDatabase();
  }

  @DynamicPropertySource
  static void datasource(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> Database.INSTANCE.getUrl());
    registry.add("spring.datasource.username", () -> Database.INSTANCE.getUsername());
    registry.add("spring.datasource.password", () -> Database.INSTANCE.getPassword());
  }

  @LocalServerPort private int port;

  @LocalManagementPort private int managementPort;

  /** 경로 변수가 있는 요청이 지표에 어떻게 남는지 보려고 인증 없이 여는 테스트 전용 endpoint. */
  @TestConfiguration(proxyBeanMethods = false)
  static class PathVariableEndpoint {
    @RestController
    static class Controller {
      @GetMapping("/api/v1/test-metrics/{id}")
      String get(@PathVariable UUID id) {
        return "ok";
      }
    }

    @Bean
    @Order(-1)
    SecurityFilterChain testMetricsChain(HttpSecurity http) throws Exception {
      return http.securityMatcher("/api/v1/test-metrics/**")
          .authorizeHttpRequests(it -> it.anyRequest().permitAll())
          .build();
    }
  }

  @Test
  void 관리_포트에만_prometheus가_있고_uri_tag는_경로_템플릿이다() {
    UUID userId = UUID.randomUUID();
    assertThat(get(port, "/api/v1/consent-documents").statusCode()).isEqualTo(200);
    assertThat(get(port, "/api/v1/test-metrics/" + userId).statusCode()).isEqualTo(200);

    HttpResponse<String> metrics = get(managementPort, "/actuator/prometheus");
    HttpResponse<String> onApp = get(port, "/actuator/prometheus");

    assertThat(managementPort).isNotEqualTo(port);
    assertThat(metrics.statusCode()).isEqualTo(200);
    assertThat(metrics.body())
        .contains("http_server_requests_seconds")
        // Grafana p95용 히스토그램 bucket(T028)
        .contains("http_server_requests_seconds_bucket")
        .contains("uri=\"/api/v1/consent-documents\"")
        .contains("uri=\"/api/v1/test-metrics/{id}\"")
        .doesNotContain(userId.toString());
    // 앱 포트에는 actuator가 없다. 앱 보안 chain이 먼저 401로 끊는다(공개 nginx는 /actuator를 넘기지도 않는다).
    assertThat(onApp.statusCode()).isEqualTo(401);
    assertThat(onApp.body()).doesNotContain("http_server_requests_seconds");
    assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
  }

  @Test
  void 로그_줄에_traceId가_붙고_마스킹은_그대로다(CapturedOutput output) {
    MDC.put("traceId", "trace0123456789");
    try {
      log.info("관측 로그 패턴 확인 refreshToken=plain-secret-value latitude=37.5665");
    } finally {
      MDC.remove("traceId");
    }

    assertThat(output.getOut())
        .contains("[trace0123456789] ")
        .contains("refreshToken=[REDACTED]")
        .doesNotContain("plain-secret-value")
        .doesNotContain("37.5665");
  }

  @SneakyThrows
  private static HttpResponse<String> get(int port, String path) {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }
}
