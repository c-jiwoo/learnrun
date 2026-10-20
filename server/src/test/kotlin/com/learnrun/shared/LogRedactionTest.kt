package com.learnrun.shared

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.encoder.PatternLayoutEncoder
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.OutputStreamAppender
import com.learnrun.run.RunSamples
import com.learnrun.support.EmbeddedPostgresSpringTest
import com.learnrun.support.TestGoogleTokens
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * T132: 가입·로그인·refresh·run 동기화를 embedded PostgreSQL 16에서 실제로 돌린 뒤
 * 로그 출력과 DB 전체에 token 평문·생년월일 원문·좌표·`accountHint` 원천 값이 없는지 본다(plan Storage, research 7절).
 *
 * 로그는 logback-spring.xml이 등록한 변환 규칙(`%msg`·`%wEx` → LogRedactor)을 그대로 쓰는 appender로 받는다.
 * 운영 기본 INFO보다 넓게 보려고 검사하는 동안 root를 DEBUG로 내린다.
 */
class LogRedactionTest : EmbeddedPostgresSpringTest() {
    private val output = ByteArrayOutputStream()
    private lateinit var appender: OutputStreamAppender<ILoggingEvent>
    private val root get() = LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME) as Logger
    private var previousLevel: Level? = null

    @BeforeEach
    fun attachAppender() {
        val context = LoggerFactory.getILoggerFactory() as LoggerContext
        val encoder =
            PatternLayoutEncoder().apply {
                this.context = context
                pattern = "%level %logger - %msg%n%wEx"
                start()
            }
        appender =
            OutputStreamAppender<ILoggingEvent>().apply {
                this.context = context
                this.encoder = encoder
                outputStream = output
                start()
            }
        previousLevel = root.level
        root.level = Level.DEBUG
        root.addAppender(appender)
    }

    @AfterEach
    fun detachAppender() {
        root.detachAppender(appender)
        root.level = previousLevel
        appender.stop()
    }

    @Test
    fun `가입·로그인·refresh·run 동기화 뒤 로그와 DB에 민감 값이 없다`() {
        val birthDate = "1990-03-07"
        val subject = "google-redaction-" + UUID.randomUUID()

        val challenge = createChallenge()
        val nonce = challenge["nonce"].asText()
        val idToken = TestGoogleTokens.idToken(subject, nonce, clock.instant())
        val signUp =
            call(
                MockMvcRequestBuilders.post("$API/auth/google"),
                mapOf(
                    "challengeId" to challenge["challengeId"].asText(),
                    "idToken" to idToken,
                    "signup" to signup("러너", birthDate, true, false, "1.0.0"),
                ),
            )
        assertEquals(200, signUp.response.status, signUp.response.contentAsString)
        val first = json(signUp)
        val login = json(signIn(subject))
        val refreshed = json(refresh(login["refreshToken"].asText()))

        val runId = UUID.randomUUID()
        val sync =
            call(
                MockMvcRequestBuilders.post("$API/me/runs:sync"),
                RunSamples.batch(
                    objectMapper,
                    RunSamples.item(objectMapper, runId, "start", RunSamples.start()),
                    RunSamples.item(objectMapper, runId, "tracking", RunSamples.tracking()),
                ),
                refreshed["accessToken"].asText(),
            )
        assertEquals(200, sync.response.status, sync.response.contentAsString)
        assertTrue(json(sync)["results"].all { it["status"].asText() == "APPLIED" }, sync.response.contentAsString)

        // 실패 경로도 로그를 남길 수 있어 함께 돌린다: 잘못된 Bearer, 회전된 refresh 재사용(family 폐기).
        call(MockMvcRequestBuilders.get("$API/me/profile"), null, "not-a-jwt.${UUID.randomUUID()}", false)
        assertEquals(401, refresh(login["refreshToken"].asText()).response.status)

        // 출력 단계 거르기가 실제 설정에 붙어 있는지: 코드가 실수로 값을 넘겨도 지워져야 한다.
        LoggerFactory.getLogger(LogRedactionTest::class.java).info(
            "실수로 남긴 값 refreshToken={} birthDate={} at {}, {}",
            refreshed["refreshToken"].asText(),
            birthDate,
            37.5665,
            126.978,
        )

        val secrets =
            buildMap {
                put("Google ID token", idToken)
                put("nonce", nonce)
                listOf(first, login, refreshed).forEachIndexed { i, pair ->
                    put("access token $i", pair["accessToken"].asText())
                    put("refresh token $i", pair["refreshToken"].asText())
                }
            }
        val birth = listOf(birthDate, "19900307", "1990.03.07", "1990/03/07")
        val coordinates = listOf("37.5665", "126.978", "37.5666", "126.9781")

        val logs = output.toString(Charsets.UTF_8)
        assertTrue(logs.contains("POST") || logs.contains("/auth/google"), "DEBUG 로그가 비어 있으면 검사가 의미 없다")
        assertTrue("[REDACTED]" in logs, "테스트가 남긴 민감 값이 지워진 흔적이 없다")
        secrets.forEach { (name, value) -> assertFalse(value in logs, "로그에 $name 평문이 있다") }
        birth.forEach { assertFalse(it in logs, "로그에 생년월일 원문 $it 이 있다") }
        coordinates.forEach { assertFalse(it in logs, "로그에 좌표 $it 이 있다") }

        val rows = allRows()
        rows.forEach { (table, row) ->
            secrets.forEach { (name, value) -> assertFalse(value in row, "$table 행에 $name 평문이 있다") }
            birth.forEach { assertFalse(it in row, "$table 행에 생년월일 원문이 있다: $row") }
            // 경로는 run 백업이라 runs.tracking에만 있어야 한다(data-model 6절). 다른 표·열로 새면 안 된다.
            coordinates.forEach { assertFalse(it in row, "$table 행(runs.tracking 제외)에 좌표 $it 이 있다: $row") }
        }
        val tracking = jdbc.queryForObject("SELECT tracking::text FROM runs WHERE id = ?", String::class.java, runId)!!
        assertTrue("37.5665" in tracking, "tracking 저장이 안 됐으면 좌표 검사가 의미 없다")

        assertAccountHintKeepsOnlyPrefix(first["accountHint"].asText(), rows)
        assertFalse(first["accountHint"].asText() in logs, "로그에 accountHint가 있다")
    }

    /**
     * 원천 무작위 값은 만들 때만 쓰고 버린다. DB에는 SHA-256 앞 16자만 `users.account_hint`에 있다(data-model 1절).
     * 원천 값을 직접 볼 수 없으니 그 값을 담을 열이 없고, 힌트가 다른 곳(전체 해시 포함)에 나오지 않는지 본다.
     */
    private fun assertAccountHintKeepsOnlyPrefix(
        hint: String,
        rows: List<Pair<String, String>>,
    ) {
        assertTrue(Regex("^[0-9a-f]{16}$").matches(hint), "accountHint 형식: $hint")
        val userColumns =
            jdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = 'users'",
                String::class.java,
            )
        assertEquals(listOf("account_hint"), userColumns.filter { "hint" in it || "seed" in it || "secret" in it })

        val stored = jdbc.queryForList("SELECT account_hint FROM users WHERE account_hint = ?", String::class.java, hint)
        assertEquals(1, stored.size)
        val occurrences = rows.count { (_, row) -> hint in row }
        assertEquals(1, occurrences, "accountHint가 users 행 밖에도 있다")
        val usersRow = rows.single { (_, row) -> hint in row }
        assertEquals("users", usersRow.first)
        assertFalse(Regex("\"$hint[0-9a-f]+").containsMatchIn(usersRow.second), "앞 16자가 아닌 긴 해시가 저장됐다")
    }

    /** 공개 schema의 모든 표 행을 JSON 문자열로 꺼낸다. runs는 경로가 든 tracking 열만 뺀다. */
    private fun allRows(): List<Pair<String, String>> {
        val tables =
            jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE'",
                String::class.java,
            )
        assertTrue("runs" in tables && "users" in tables && "auth_sessions" in tables)
        return tables.flatMap { table ->
            val select = if (table == "runs") "(to_jsonb(t) - 'tracking')::text" else "to_jsonb(t)::text"
            jdbc.queryForList("SELECT $select FROM \"$table\" t", String::class.java).map { table to it }
        }
    }
}
