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
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 016 T024: 지표는 관리 포트에만 있고, 요청 지표에 유저 ID가 들어가지 않으며, 로그 줄에 traceId가 붙는다(research R9). */
// 테스트는 기본으로 지표 export를 끄므로 다시 켠다.
@AutoConfigureObservability(tracing = false)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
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

  @Test
  void 관리_포트에만_prometheus가_있고_uri_tag에_유저_ID가_없다() {
    UUID userId = UUID.randomUUID();
    assertThat(get(port, "/api/v1/consent-documents").statusCode()).isEqualTo(200);
    get(port, "/api/v1/admin/users/" + userId);

    HttpResponse<String> metrics = get(managementPort, "/actuator/prometheus");
    HttpResponse<String> onApp = get(port, "/actuator/prometheus");

    assertThat(managementPort).isNotEqualTo(port);
    assertThat(metrics.statusCode()).isEqualTo(200);
    assertThat(metrics.body())
        .contains("http_server_requests_seconds")
        // Grafana p95용 히스토그램 bucket(T028)
        .contains("http_server_requests_seconds_bucket")
        .contains("uri=\"/api/v1/consent-documents\"")
        .doesNotContain(userId.toString());
    assertThat(onApp.statusCode()).isNotEqualTo(200);
    assertThat(onApp.body()).doesNotContain("http_server_requests_seconds");
    assertThat(get(managementPort, "/actuator/health").statusCode()).isEqualTo(200);
  }

  @Test
  void 로그_줄에_traceId가_붙는다(CapturedOutput output) {
    MDC.put("traceId", "trace0123456789");
    try {
      log.info("관측 로그 패턴 확인");
    } finally {
      MDC.remove("traceId");
    }

    assertThat(output.getOut()).contains("[trace0123456789] ");
  }

  @SneakyThrows
  private static HttpResponse<String> get(int port, String path) {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }
}
