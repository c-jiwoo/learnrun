package com.learnrun.support

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres
import org.flywaydb.core.Flyway
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.util.UUID
import javax.sql.DataSource

/**
 * Docker 없이 실제 PostgreSQL 16 바이너리를 띄운다(zonky embedded-postgres).
 * migration 적용과 SQL 동작 확인용이다. 계약·통합 테스트는 PostgresIntegrationTest(Testcontainers)를 쓴다.
 */
object EmbeddedPostgresSupport {
    private val server: EmbeddedPostgres by lazy {
        EmbeddedPostgres.builder().start().also { pg ->
            Runtime.getRuntime().addShutdownHook(Thread { pg.close() })
        }
    }

    val serverVersion: String
        get() =
            server.postgresDatabase.connection.use { c ->
                c.createStatement().executeQuery("SHOW server_version").use { rs ->
                    rs.next()
                    rs.getString(1)
                }
            }

    /** 테스트마다 빈 database를 새로 만든다. */
    fun newDatabase(): DataSource {
        val name = "t_" + UUID.randomUUID().toString().replace("-", "")
        server.postgresDatabase.connection.use { it.createStatement().execute("CREATE DATABASE $name") }
        return DriverManagerDataSource(server.getJdbcUrl("postgres", name), "postgres", "postgres")
    }

    fun flyway(
        dataSource: DataSource,
        target: String? = null,
    ): Flyway =
        Flyway
            .configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .apply { if (target != null) target(target) }
            .load()

    fun migratedDatabase(): DataSource = newDatabase().also { flyway(it).migrate() }
}
