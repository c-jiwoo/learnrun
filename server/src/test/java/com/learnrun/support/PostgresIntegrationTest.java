package com.learnrun.support;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** PostgreSQL 16(Testcontainers) 위에서 앱 전체를 띄운다. Docker가 없으면 건너뛴다. */
@Testcontainers(disabledWithoutDocker = true)
// 컨테이너는 클래스마다 재시작하므로 이전 JDBC URL을 가진 컨텍스트를 재사용하지 않는다.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
public abstract class PostgresIntegrationTest extends ApiIntegrationTest {
  @Container @ServiceConnection
  public static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");
}
