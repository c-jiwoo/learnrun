package com.learnrun.consent

import com.fasterxml.jackson.databind.JsonNode
import com.learnrun.shared.event.ConsentWithdrawn
import com.learnrun.support.EmbeddedPostgresIntegrationTest
import com.learnrun.support.MutableClock
import com.learnrun.support.TestAccount
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.test.web.servlet.MvcResult
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** T118: 동의 이력 규칙(data-model 14절)과 ConsentWithdrawn 발행을 실제 PostgreSQL 16(embedded)에서 확인한다. */
@Import(ConsentHistoryIntegrationTest.Config::class)
class ConsentHistoryIntegrationTest : EmbeddedPostgresIntegrationTest() {
    @Autowired
    private lateinit var clock: MutableClock

    @Autowired
    private lateinit var events: RecordedConsentEvents

    @Autowired
    private lateinit var consents: ConsentService

    @BeforeEach
    fun reset() {
        clock.now = Instant.now().truncatedTo(ChronoUnit.MILLIS)
        events.clear()
    }

    @AfterEach
    fun removeDocuments() = ConsentSamples.deleteAddedDocuments(jdbc)

    @Test
    fun `같은 종류·버전의 활성 동의는 하나뿐이라 다시 보내도 같은 행을 준다`() {
        val account = createAccount()
        val first = json(record(account, ConsentKind.AI_FEEDBACK))
        clock.advance(Duration.ofMinutes(1))

        val second = json(record(account, ConsentKind.AI_FEEDBACK))

        assertEquals(first, second)
        assertEquals(1, activeRows(account, ConsentKind.AI_FEEDBACK))
    }

    @Test
    fun `같은 종류·버전에 mutationId만 다른 동의가 동시에 와도 500 없이 같은 행 하나를 준다`() {
        repeat(5) {
            val account = createAccount()
            val results =
                concurrently(
                    List(4) {
                        {
                            consents.record(
                                account.userId,
                                ConsentCreate(UUID.randomUUID(), ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION),
                            )
                        }
                    },
                )

            assertEquals(1, results.map { it.id }.toSet().size)
            assertEquals(1, activeRows(account, ConsentKind.AI_FEEDBACK))
        }
    }

    @Test
    fun `agreedAt·serverReceivedAt이 같으면 id(문자열 순서)가 큰 행을 최신으로 본다`() {
        val account = createAccount()
        val at = clock.now.minus(Duration.ofDays(1))
        val withdrawn = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.TRAINING, at, withdrawnAt = at)
        val active = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.TRAINING, at)
        val latest = maxOf(withdrawn, active, compareBy { it.toString() })

        val training = effective(json(get(account, CONSENTS)), ConsentKind.TRAINING)

        assertEquals(latest.toString(), training["consentId"].asText())
        assertEquals(if (latest == active) "GRANTED" else "WITHDRAWN", training["status"].asText())
    }

    @Test
    fun `철회 뒤 재동의는 새 id 행을 더하고 이전 행은 남긴다`() {
        val account = createAccount()
        val first = json(record(account, ConsentKind.AI_FEEDBACK))["id"].asText()
        clock.advance(Duration.ofMinutes(1))
        withdraw(account, first, clock.now)
        clock.advance(Duration.ofMinutes(1))

        val renewed = json(record(account, ConsentKind.AI_FEEDBACK))

        assertNotEquals(first, renewed["id"].asText())
        assertEquals(clock.now, Instant.parse(renewed["agreedAt"].asText()))
        val view = json(get(account, CONSENTS))
        assertEquals(listOf(first, renewed["id"].asText()), view["records"].map { it["id"].asText() })
        assertTrue(!view["records"][0]["withdrawnAt"].isNull)
        val ai = effective(view, ConsentKind.AI_FEEDBACK)
        assertEquals("GRANTED", ai["status"].asText())
        assertEquals(renewed["id"], ai["consentId"])
    }

    @Test
    fun `새 문구가 발효되면 RECONSENT_REQUIRED이고 이전 버전 동의는 409, 새 버전 동의는 새 행이다`() {
        val account = createAccount()
        val old = json(record(account, ConsentKind.AI_FEEDBACK))["id"].asText()
        ConsentSamples.insertDocument(jdbc, ConsentKind.AI_FEEDBACK, "1.1.0", clock.now.plusSeconds(60))
        assertEquals("GRANTED", effective(json(get(account, CONSENTS)), ConsentKind.AI_FEEDBACK)["status"].asText(), "발효 전")
        clock.advance(Duration.ofMinutes(2))

        val required = effective(json(get(account, CONSENTS)), ConsentKind.AI_FEEDBACK)
        assertEquals("RECONSENT_REQUIRED", required["status"].asText())
        assertEquals(old, required["consentId"].asText())

        val stale = record(account, ConsentKind.AI_FEEDBACK)
        assertEquals(409, stale.response.status)
        assertEquals("CONSENT_VERSION_CHANGED", json(stale)["error"]["code"].asText())
        assertEquals("1.1.0", json(stale)["error"]["details"]["currentTextVersion"].asText())

        val renewed = json(record(account, ConsentKind.AI_FEEDBACK, textVersion = "1.1.0"))
        assertNotEquals(old, renewed["id"].asText())
        val view = json(get(account, CONSENTS))
        assertEquals(listOf("1.0.0", "1.1.0"), view["records"].map { it["textVersion"].asText() })
        assertTrue(view["records"][0]["withdrawnAt"].isNull, "이전 버전 행은 지우거나 바꾸지 않는다")
        assertEquals(renewed["id"], effective(view, ConsentKind.AI_FEEDBACK)["consentId"])
    }

    @Test
    fun `offline 철회는 기기 시각을 withdrawalObservedAt에 남기고 효력 시각은 서버 시각을 넘지 않는다`() {
        val account = createAccount()
        val agreedAt = clock.now.minus(Duration.ofDays(2))
        val past = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.AI_FEEDBACK, agreedAt)
        val future = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.TRAINING, agreedAt)

        // 서버가 알기 전에 기기에서 철회했다. 더 이른 시각부터 막는다.
        val observed = clock.now.minus(Duration.ofHours(3))
        val offline = json(withdraw(account, past.toString(), observed))
        assertEquals(observed, Instant.parse(offline["withdrawnAt"].asText()))
        assertEquals(observed, Instant.parse(offline["withdrawalObservedAt"].asText()))
        assertEquals(agreedAt, Instant.parse(offline["serverReceivedAt"].asText()))

        // 기기 시계가 앞서 있어도 클라이언트 시각만으로 허용 기간을 늘리지 않는다.
        val ahead = clock.now.plus(Duration.ofHours(5))
        val skewed = json(withdraw(account, future.toString(), ahead))
        assertEquals(clock.now, Instant.parse(skewed["withdrawnAt"].asText()))
        assertEquals(ahead, Instant.parse(skewed["withdrawalObservedAt"].asText()))
    }

    @Test
    fun `동의보다 앞선 기기 철회 시각은 효력 시각을 동의 시각으로 맞춘다`() {
        val account = createAccount()
        val created = json(record(account, ConsentKind.TRAINING))
        val observed = clock.now.minus(Duration.ofMinutes(10))
        clock.advance(Duration.ofMinutes(1))

        val withdrawn = json(withdraw(account, created["id"].asText(), observed))

        assertEquals(created["agreedAt"], withdrawn["withdrawnAt"])
        assertEquals(observed, Instant.parse(withdrawn["withdrawalObservedAt"].asText()))
    }

    @Test
    fun `철회 커밋 뒤 ConsentWithdrawn을 한 번만 낸다`() {
        val account = createAccount()
        val id = json(record(account, ConsentKind.AI_FEEDBACK))["id"].asText()
        clock.advance(Duration.ofMinutes(1))
        val mutationId = UUID.randomUUID()

        val withdrawn = json(withdraw(account, id, clock.now, mutationId))
        withdraw(account, id, clock.now, mutationId)
        withdraw(account, id, clock.now.plusSeconds(10))
        withdraw(account, UUID.randomUUID().toString(), clock.now)

        val event = events.all.single()
        assertEquals(account.userId, event.userId)
        assertEquals(UUID.fromString(id), event.consentId)
        assertEquals(ConsentKind.AI_FEEDBACK, event.kind)
        assertEquals(Instant.parse(withdrawn["withdrawnAt"].asText()), event.withdrawnAt)
    }

    @Test
    fun `동의 기록과 철회는 CONSENT 변경 번호를 남긴다`() {
        val account = createAccount()
        val id = json(record(account, ConsentKind.TRAINING))["id"].asText()
        withdraw(account, id, clock.now)

        val revisions =
            jdbc.queryForList(
                "SELECT revision FROM change_log WHERE user_id = ? AND entity_type = 'CONSENT' AND entity_id = ? ORDER BY change_seq",
                Long::class.java,
                account.userId,
                UUID.fromString(id),
            )
        assertEquals(listOf(1L, 2L), revisions)
    }

    private fun record(
        account: TestAccount,
        kind: ConsentKind,
        textVersion: String = ConsentSamples.SEED_VERSION,
    ): MvcResult =
        post(account, CONSENTS, mapOf("mutationId" to UUID.randomUUID().toString(), "kind" to kind.name, "textVersion" to textVersion))

    private fun withdraw(
        account: TestAccount,
        consentId: String,
        observedAt: Instant,
        mutationId: UUID = UUID.randomUUID(),
    ): MvcResult =
        post(account, "$CONSENTS/$consentId/withdraw", mapOf("mutationId" to mutationId.toString(), "observedAt" to observedAt.toString()))

    private fun activeRows(
        account: TestAccount,
        kind: ConsentKind,
    ): Int =
        jdbc.queryForObject(
            "SELECT count(*) FROM consent_records WHERE user_id = ? AND kind = ? AND withdrawn_at IS NULL",
            Int::class.java,
            account.userId,
            kind.name,
        )!!

    private fun effective(
        view: JsonNode,
        kind: ConsentKind,
    ): JsonNode = view["effective"].single { it["kind"].asText() == kind.name }

    private fun <T> concurrently(tasks: List<() -> T>): List<T> {
        val pool = Executors.newFixedThreadPool(tasks.size)
        try {
            val ready = CountDownLatch(1)
            val futures = tasks.map { task -> pool.submit<T> { ready.await().let { task() } } }
            ready.countDown()
            return futures.map { it.get(30, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun json(result: MvcResult): JsonNode = objectMapper.readTree(result.response.contentAsString)

    class RecordedConsentEvents {
        val all = CopyOnWriteArrayList<ConsentWithdrawn>()

        fun clear() = all.clear()

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        fun on(event: ConsentWithdrawn) {
            all += event
        }
    }

    @TestConfiguration
    class Config {
        @Bean
        @Primary
        fun mutableClock() = MutableClock()

        @Bean
        fun recordedConsentEvents() = RecordedConsentEvents()
    }

    companion object {
        private const val CONSENTS = "/api/v1/me/consents"
    }
}
