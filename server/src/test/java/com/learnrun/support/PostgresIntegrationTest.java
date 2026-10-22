package com.learnrun.support;

import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * PostgreSQL 16(Testcontainers) 위에서 앱 전체를 띄운다. Docker가 없으면 건너뛴다. 컨테이너는 JVM당 한 번만 띄워, 캐시된 Spring
 * context가 테스트 클래스가 바뀌어도 같은 DB 포트를 쓰게 한다.
 */
@Testcontainers(disabledWithoutDocker = true)
public abstract class PostgresIntegrationTest extends ApiIntegrationTest {
  @ServiceConnection
  public static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

  // @Container를 쓰면 클래스마다 컨테이너가 내려간다. 정리는 Testcontainers Ryuk이 JVM 종료 때 한다.
  static {
    if (DockerClientFactory.instance().isDockerAvailable()) {
      postgres.start();
    }
  }
}
