package com.learnrun.support

import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

/**
 * embedded PostgreSQL 16 위에서 앱 전체를 띄운다. Docker 없이 실제 DB 동작을 확인할 때 쓴다.
 * 이 기반을 쓰는 테스트는 같은 database 하나를 나눠 쓰고, 테스트마다 계정 행을 지워 비운다.
 */
abstract class EmbeddedPostgresIntegrationTest : ApiIntegrationTest() {
    companion object {
        private val url: String by lazy { (EmbeddedPostgresSupport.newDatabase() as DriverManagerDataSource).url!! }

        @JvmStatic
        @DynamicPropertySource
        fun embeddedDataSource(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") { url }
            registry.add("spring.datasource.username") { "postgres" }
            registry.add("spring.datasource.password") { "postgres" }
        }
    }
}
