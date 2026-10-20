package com.learnrun.support;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** PostgreSQL 16(Testcontainers) 위에서 앱 전체를 띄운다. Docker가 없으면 건너뛴다. */
@Testcontainers(disabledWithoutDocker = true)
public abstract class PostgresIntegrationTest extends ApiIntegrationTest {
  @Container @ServiceConnection
  public static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");
}
