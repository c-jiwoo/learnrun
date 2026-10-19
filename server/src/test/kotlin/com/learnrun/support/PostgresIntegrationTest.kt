package com.learnrun.support

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.testcontainers.containers.PostgreSQLContainer
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

data class TestAccount(
    val userId: UUID,
    val sessionId: UUID,
    val accessToken: String,
)

/**
 * PostgreSQL 16(Testcontainers) 위에서 앱 전체를 띄우는 테스트 기반.
 * Docker가 없으면 건너뛴다. 요청·응답은 [contract]로 openapi.yaml과 대조한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
abstract class PostgresIntegrationTest {
    @Autowired
    protected lateinit var mockMvc: MockMvc

    @Autowired
    protected lateinit var jdbc: JdbcTemplate

    @Autowired
    protected lateinit var objectMapper: ObjectMapper

    protected val contract: OpenApiContractValidator = OpenApiContractValidator.shared

    @BeforeEach
    fun cleanDatabase() {
        // 계정 행을 지우면 사용자 소유 표는 cascade로 함께 지워진다. 동의 문구 seed는 남긴다.
        jdbc.execute("DELETE FROM users")
    }

    protected fun createAccount(): TestAccount {
        val userId = UUID.randomUUID()
        val sessionId = UUID.randomUUID()
        val now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        jdbc.update(
            """
            INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
            VALUES (?, 'GOOGLE', ?, '러너', ?, 'ACTIVE', ?, ?, ?)
            """.trimIndent(),
            userId,
            "google-" + userId,
            now.atOffset(ZoneOffset.UTC),
            now.atOffset(ZoneOffset.UTC),
            LocalDate.now(ZoneOffset.UTC),
            userId.toString().replace("-", "").take(16),
        )
        jdbc.update(
            """
            INSERT INTO user_profiles (user_id, axis, target_distance_meters, goal, weekly_frequency, default_phone_position, updated_at)
            VALUES (?, 'RECORD', 5000, CAST(? AS jsonb), 3, NULL, ?)
            """.trimIndent(),
            userId,
            """{"axis":"RECORD","distanceMeters":5000.0}""",
            now.atOffset(ZoneOffset.UTC),
        )
        jdbc.update(
            """
            INSERT INTO auth_sessions (id, user_id, family_id, refresh_token_hash, created_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            sessionId,
            userId,
            UUID.randomUUID(),
            UUID.randomUUID().toString().replace("-", ""),
            now.atOffset(ZoneOffset.UTC),
            now.plus(30, ChronoUnit.DAYS).atOffset(ZoneOffset.UTC),
        )
        return TestAccount(userId, sessionId, TestTokens.access(userId, sessionId))
    }

    /** 측정·스테이지가 참조하는 run을 run 동기화(US4) 없이 직접 넣는다. */
    protected fun insertRun(
        userId: UUID,
        kind: String = "ASSESSMENT",
        startedAt: Instant = Instant.parse("2026-10-12T00:00:00Z"),
        judgementStatus: String = "PENDING",
        judgementJson: String? = null,
        challengeStageNumber: Int? = null,
    ): UUID {
        val runId = UUID.randomUUID()
        val local = startedAt.atZone(ZoneOffset.UTC).toLocalDate()
        val monday = local.minusDays((local.dayOfWeek.value - 1).toLong())
        val snapshot = objectMapper.writeValueAsString(mapOf("kind" to kind, "challengeStageNumber" to challengeStageNumber))
        jdbc.update(
            """
            INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
                              judgement_status, start_snapshot, judgement, updated_at)
            VALUES (?, ?, '1.1.0', ?, 'PHONE', ?, 'UTC', ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?)
            """.trimIndent(),
            runId,
            userId,
            kind,
            startedAt.atOffset(ZoneOffset.UTC),
            local,
            monday,
            judgementStatus,
            snapshot,
            judgementJson,
            startedAt.atOffset(ZoneOffset.UTC),
        )
        return runId
    }

    /** 요청을 보내고 계약과 대조한다. 일부러 틀린 요청은 [checkRequest]=false로 응답만 본다. */
    protected fun call(
        account: TestAccount?,
        builder: MockHttpServletRequestBuilder,
        body: Any? = null,
        checkRequest: Boolean = true,
    ): MvcResult {
        account?.let { builder.header("Authorization", "Bearer ${it.accessToken}") }
        body?.let {
            builder.contentType(MediaType.APPLICATION_JSON).content(if (it is String) it else objectMapper.writeValueAsString(it))
        }
        val result = mockMvc.perform(builder).andReturn()
        if (checkRequest) {
            contract.assertValid(result)
        } else {
            contract.assertValidResponse(result)
        }
        return result
    }

    protected fun get(
        account: TestAccount?,
        path: String,
    ): MvcResult = call(account, MockMvcRequestBuilders.get(path))

    protected fun post(
        account: TestAccount?,
        path: String,
        body: Any,
        checkRequest: Boolean = true,
    ): MvcResult = call(account, MockMvcRequestBuilders.post(path), body, checkRequest)

    companion object {
        @JvmField
        @Container
        @ServiceConnection
        val postgres: PostgreSQLContainer<*> = PostgreSQLContainer("postgres:16")
    }
}
