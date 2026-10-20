package com.learnrun.support;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import javax.sql.DataSource;
import lombok.SneakyThrows;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.lang.Nullable;

/**
 * Docker 없이 실제 PostgreSQL 16 바이너리를 띄운다(zonky embedded-postgres). migration 적용과 SQL 동작 확인용이다. 계약·통합
 * 테스트는 PostgresIntegrationTest(Testcontainers)를 쓴다.
 */
public final class EmbeddedPostgresSupport {
  private EmbeddedPostgresSupport() {}

  // 처음 쓸 때 한 번만 띄운다.
  private static final class Server {
    static final EmbeddedPostgres INSTANCE = start();

    @SneakyThrows
    private static EmbeddedPostgres start() {
      EmbeddedPostgres pg = EmbeddedPostgres.builder().start();
      Runtime.getRuntime().addShutdownHook(new Thread(() -> close(pg)));
      return pg;
    }

    @SneakyThrows
    private static void close(EmbeddedPostgres pg) {
      pg.close();
    }
  }

  @SneakyThrows
  public static String serverVersion() {
    try (Connection c = Server.INSTANCE.getPostgresDatabase().getConnection();
        Statement statement = c.createStatement();
        ResultSet rs = statement.executeQuery("SHOW server_version")) {
      rs.next();
      return rs.getString(1);
    }
  }

  /** 테스트마다 빈 database를 새로 만든다. */
  @SneakyThrows
  public static DataSource newDatabase() {
    String name = "t_" + UUID.randomUUID().toString().replace("-", "");
    try (Connection c = Server.INSTANCE.getPostgresDatabase().getConnection();
        Statement statement = c.createStatement()) {
      statement.execute("CREATE DATABASE " + name);
    }
    return new DriverManagerDataSource(
        Server.INSTANCE.getJdbcUrl("postgres", name), "postgres", "postgres");
  }

  public static Flyway flyway(DataSource dataSource) {
    return flyway(dataSource, null);
  }

  public static Flyway flyway(DataSource dataSource, @Nullable String target) {
    FluentConfiguration configuration =
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration");
    if (target != null) {
      configuration.target(target);
    }
    return configuration.load();
  }

  public static DataSource migratedDatabase() {
    DataSource dataSource = newDatabase();
    flyway(dataSource).migrate();
    return dataSource;
  }
}
