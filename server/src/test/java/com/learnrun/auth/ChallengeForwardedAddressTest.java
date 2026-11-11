package com.learnrun.auth;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * S15P31E104-537: nginx 뒤에서도 challenge 제한이 실제 client 주소별로 걸리는지 확인한다. RemoteIpValve는 Tomcat에만 있어
 * MockMvc가 아니라 실제 포트로 부른다. 테스트 client는 127.0.0.1(신뢰 대역)에서 붙으므로 운영의 nginx·docker-proxy 자리와 같다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ChallengeForwardedAddressTest {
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

  @Autowired private ChallengeRateLimiter challengeLimiter;

  @BeforeEach
  void resetLimiter() {
    challengeLimiter.clear();
  }

  @Test
  @DisplayName("프록시가 넘긴 client 주소가 다르면 challenge 제한을 따로 센다")
  void limitsPerForwardedClient() {
    for (int i = 0; i < ChallengeRateLimiter.DEFAULT_CAPACITY; i++) {
      assertThat(challengeFor("198.51.100.1")).isEqualTo(201);
    }

    assertThat(challengeFor("198.51.100.1")).isEqualTo(429);
    // 같은 프록시(127.0.0.1)를 거쳐도 다른 사용자는 막지 않는다.
    assertThat(challengeFor("198.51.100.2")).isEqualTo(201);
  }

  @Test
  @DisplayName("X-Forwarded-For 앞쪽 값을 바꿔 보내도 nginx가 붙인 끝 주소로 센다")
  void ignoresSpoofedLeadingAddresses() {
    // nginx는 $proxy_add_x_forwarded_for로 client가 보낸 값 뒤에 실제 주소를 붙인다.
    for (int i = 0; i < ChallengeRateLimiter.DEFAULT_CAPACITY; i++) {
      assertThat(challengeFor("203.0.113." + i + ", 198.51.100.9")).isEqualTo(201);
    }

    assertThat(challengeFor("203.0.113.99, 198.51.100.9")).isEqualTo(429);
  }

  @SneakyThrows
  private int challengeFor(String forwardedFor) {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/auth/challenges"))
            .header("X-Forwarded-For", forwardedFor)
            .POST(HttpRequest.BodyPublishers.noBody())
            .build();
    return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
  }
}
