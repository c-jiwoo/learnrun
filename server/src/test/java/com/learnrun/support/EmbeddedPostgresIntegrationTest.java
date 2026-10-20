package com.learnrun.support;

import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * embedded PostgreSQL 16 위에서 앱 전체를 띄운다. Docker 없이 실제 DB 동작을 확인할 때 쓴다. 이 기반을 쓰는 테스트는 같은 database 하나를
 * 나눠 쓰고, 테스트마다 계정 행을 지워 비운다.
 */
public abstract class EmbeddedPostgresIntegrationTest extends ApiIntegrationTest {
  // 처음 쓸 때 한 번만 만든다.
  private static final class Database {
    static final String URL =
        ((DriverManagerDataSource) EmbeddedPostgresSupport.newDatabase()).getUrl();
  }

  @DynamicPropertySource
  static void embeddedDataSource(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> Database.URL);
    registry.add("spring.datasource.username", () -> "postgres");
    registry.add("spring.datasource.password", () -> "postgres");
  }
}
