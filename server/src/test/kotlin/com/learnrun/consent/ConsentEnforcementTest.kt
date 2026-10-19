package com.learnrun.consent

import com.learnrun.run.BatchItemResult
import com.learnrun.run.BatchItemStatus
import com.learnrun.run.RunBatch
import com.learnrun.run.RunSamples
import com.learnrun.run.RunSamples.batch
import com.learnrun.run.RunSamples.item
import com.learnrun.run.RunSyncService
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
import java.time.Instant
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * T119: 시작 snapshot 동의 참조 + 서버 이력으로 정하는 전송 허용(SC-007, research 7절, 010 research R2).
 * fixture `CONSENT_WITHDRAWN`·`RECONSENTED`와 같은 주(2026-10-26 월)를 서버에서 재생한다.
 * run은 run 동기화(RunSyncService)로 올려 RunConsentVerifier도 함께 지난다.
 */
@Import(ConsentEnforcementTest.Config::class)
class ConsentEnforcementTest : EmbeddedPostgresIntegrationTest() {
    @Autowired
    private lateinit var clock: MutableClock

    @Autowired
    private lateinit var runSync: RunSyncService

    @Autowired
    private lateinit var consents: ConsentService

    @Autowired
    private lateinit var policy: ConsentPolicyService

    @BeforeEach
    fun fixClock() {
        clock.now = NOW
    }

    @AfterEach
    fun removeDocuments() = ConsentSamples.deleteAddedDocuments(jdbc)

    @Test
    fun `CONSENT_WITHDRAWN 철회 뒤 시작한 run은 aiConsentId가 null이고 이전 run도 미발송 요청은 불허한다`() {
        val account = createAccount()
        val ai = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.AI_FEEDBACK, AGREED_AT)
        val training = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.TRAINING, AGREED_AT)
        val before = UUID.randomUUID()
        sync(
            account,
            item(objectMapper, before, "start", start(TUESDAY, ai, training)),
            item(objectMapper, before, "tracking", RunSamples.tracking()),
            item(objectMapper, before, "report", RunSamples.report()),
        )
        assertTrue(policy.decide(account.userId, before, ConsentKind.AI_FEEDBACK).allowed, "철회 전에는 허용")
        val runBefore = runRow(before)

        consents.withdraw(account.userId, ai, ConsentWithdraw(UUID.randomUUID(), WEDNESDAY_NOON))
        val after = UUID.randomUUID()
        sync(account, item(objectMapper, after, "start", start(THURSDAY, null, training)))

        assertNull(storedConsentId(after, "aiConsentId"))
        assertDenied(account, after, ConsentKind.AI_FEEDBACK, ConsentDenial.NONE_AT_START)
        assertDenied(account, before, ConsentKind.AI_FEEDBACK, ConsentDenial.WITHDRAWN)
        assertTrue(policy.decide(account.userId, before, ConsentKind.TRAINING).allowed, "철회하지 않은 용도는 그대로")
        assertTrue(policy.decide(account.userId, after, ConsentKind.TRAINING).allowed)
        // 철회는 과거 run의 동의 참조와 이미 만든 결과(report)를 바꾸지 않는다. 생성된 피드백 보존은 010이 이 판단 위에서 지킨다.
        assertEquals(ai.toString(), storedConsentId(before, "aiConsentId"))
        assertEquals(runBefore, runRow(before))
    }

    @Test
    fun `철회한 동의 id를 들고 철회 뒤 시작한 run은 저장하되 전송은 불허한다`() {
        val account = createAccount()
        val ai = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.AI_FEEDBACK, AGREED_AT)
        consents.withdraw(account.userId, ai, ConsentWithdraw(UUID.randomUUID(), WEDNESDAY_NOON))
        val runId = UUID.randomUUID()

        // 다른 기기가 철회를 모른 채 시작한 run이다. 기록은 잃지 않는다.
        val result = sync(account, item(objectMapper, runId, "start", start(THURSDAY, ai, null))).single()

        assertEquals(BatchItemStatus.APPLIED, result.status)
        assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.WITHDRAWN_BEFORE_START)
    }

    @Test
    fun `시작 때 미동의였던 run은 나중에 동의해도 불허한다`() {
        val account = createAccount()
        val unconsented = UUID.randomUUID()
        sync(account, item(objectMapper, unconsented, "start", start(TUESDAY, null, null)))

        consents.record(account.userId, ConsentCreate(UUID.randomUUID(), ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION))

        assertDenied(account, unconsented, ConsentKind.AI_FEEDBACK, ConsentDenial.NONE_AT_START)
        assertDenied(account, unconsented, ConsentKind.TRAINING, ConsentDenial.NONE_AT_START)
    }

    @Test
    fun `시작보다 늦게 서버에 기록된 동의를 가리키는 run은 불허한다`() {
        val account = createAccount()
        // offline 재동의 뒤 ack 전에 시작한 run. 서버 agreedAt은 수신 시각이라 시작보다 늦다.
        val lateConsent = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.AI_FEEDBACK, THURSDAY)
        val runId = UUID.randomUUID()

        sync(account, item(objectMapper, runId, "start", start(TUESDAY, lateConsent, null)))

        assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.AGREED_AFTER_START)
    }

    @Test
    fun `offline 동의는 기기 동의 시각(agreedObservedAt)을 agreedAt으로 써서 그 뒤 시작한 run을 허용한다`() {
        val account = createAccount()
        // 화요일 시작 전에 offline으로 동의하고, 동기화는 NOW(11-02)에 됐다.
        val observed = TUESDAY.minusSeconds(600)
        val consent = consents.record(account.userId, create(ConsentKind.AI_FEEDBACK, observed))
        val runId = UUID.randomUUID()

        sync(account, item(objectMapper, runId, "start", start(TUESDAY, consent.id, null)))

        assertEquals(observed, consent.agreedAt)
        assertEquals(NOW, consent.serverReceivedAt)
        assertNull(policy.startDenial(account.userId, ConsentKind.AI_FEEDBACK, consent.id, TUESDAY))
        assertTrue(policy.decide(account.userId, runId, ConsentKind.AI_FEEDBACK).allowed)
    }

    @Test
    fun `agreedObservedAt이 없으면 서버 수신 시각이 agreedAt이라 그 전에 시작한 run은 불허한다`() {
        val account = createAccount()
        val consent = consents.record(account.userId, create(ConsentKind.AI_FEEDBACK, null))
        val runId = UUID.randomUUID()

        sync(account, item(objectMapper, runId, "start", start(TUESDAY, consent.id, null)))

        assertEquals(NOW, consent.agreedAt)
        assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.AGREED_AFTER_START)
    }

    @Test
    fun `agreedObservedAt은 서버 시각을 넘지 않고 문구 발효 시각과 이전 동의 시각보다 앞서지 않는다`() {
        val account = createAccount()
        // 기기 시계가 앞서 있어도 서버 시각까지만 인정한다.
        val ahead = consents.record(account.userId, create(ConsentKind.TRAINING, NOW.plusSeconds(18_000)))
        assertEquals(NOW, ahead.agreedAt)

        // 문구 발효 전 시각은 발효 시각으로 맞춘다.
        ConsentSamples.insertDocument(jdbc, ConsentKind.AI_FEEDBACK, V2, V2_EFFECTIVE_AT)
        val early = consents.record(account.userId, create(ConsentKind.AI_FEEDBACK, AGREED_AT, V2))
        assertEquals(V2_EFFECTIVE_AT, early.agreedAt)

        // 철회 뒤 재동의가 이전 동의보다 이른 시각으로 오면 이전 행이 최신으로 읽혀 효력이 뒤집히므로 이전 동의 시각으로 맞춘다.
        consents.withdraw(account.userId, early.id, ConsentWithdraw(UUID.randomUUID(), NOW))
        clock.now = NOW.plusSeconds(60)
        val renewed = consents.record(account.userId, create(ConsentKind.AI_FEEDBACK, V2_EFFECTIVE_AT.minusSeconds(60), V2))
        assertEquals(V2_EFFECTIVE_AT, renewed.agreedAt)
        val ai = policy.effective(account.userId).single { it.kind == ConsentKind.AI_FEEDBACK }
        assertEquals(EffectiveStatus.GRANTED, ai.status)
        assertEquals(renewed.id, ai.consentId)
    }

    @Test
    fun `RECONSENTED 새 버전 발효 뒤에는 재동의 전까지 막고 재동의 뒤 시작한 run만 새 id로 허용한다`() {
        val account = createAccount()
        val v1 = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.AI_FEEDBACK, AGREED_AT)
        ConsentSamples.insertDocument(jdbc, ConsentKind.AI_FEEDBACK, V2, V2_EFFECTIVE_AT)
        val before = UUID.randomUUID()
        val between = UUID.randomUUID()
        sync(
            account,
            item(objectMapper, before, "start", start(TUESDAY, v1, null)),
            // 새 문구 발효 뒤, 재동의 전에 이전 동의 id로 시작했다.
            item(objectMapper, between, "start", start(V2_EFFECTIVE_AT.plusSeconds(3_600), v1, null)),
        )

        assertDenied(account, before, ConsentKind.AI_FEEDBACK, ConsentDenial.RECONSENT_REQUIRED)

        val renewed = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.AI_FEEDBACK, WEDNESDAY_NOON, textVersion = V2)
        val after = UUID.randomUUID()
        sync(account, item(objectMapper, after, "start", start(THURSDAY, renewed, null)))

        val allowed = policy.decide(account.userId, after, ConsentKind.AI_FEEDBACK)
        assertTrue(allowed.allowed)
        assertEquals(renewed, allowed.consentId)
        assertDenied(account, between, ConsentKind.AI_FEEDBACK, ConsentDenial.OUTDATED_AT_START)
        // 시작 때 유효했고 철회하지 않은 동의라 효력이 다시 GRANTED가 되면 허용한다(010 research R2 1~4).
        assertTrue(policy.decide(account.userId, before, ConsentKind.AI_FEEDBACK).allowed)
        assertEquals(v1.toString(), storedConsentId(before, "aiConsentId"), "과거 run에 새 동의를 소급하지 않는다")
    }

    @Test
    fun `서버가 모르는 동의 id는 run을 저장하고 전송만 막는다`() {
        val account = createAccount()
        val other = createAccount()
        val othersConsent = ConsentSamples.insertConsent(jdbc, other.userId, ConsentKind.AI_FEEDBACK, AGREED_AT)
        val localOnly = UUID.randomUUID()
        val ids = listOf(UUID.randomUUID(), UUID.randomUUID())

        val results =
            sync(
                account,
                item(objectMapper, ids[0], "start", start(TUESDAY, localOnly, null)),
                item(objectMapper, ids[1], "start", start(TUESDAY, othersConsent, null)),
            )

        assertEquals(listOf(BatchItemStatus.APPLIED, BatchItemStatus.APPLIED), results.map { it.status })
        ids.forEach { assertDenied(account, it, ConsentKind.AI_FEEDBACK, ConsentDenial.UNKNOWN) }
    }

    @Test
    fun `다른 종류 동의를 가리키는 시작 snapshot은 422로 거절한다`() {
        val account = createAccount()
        val training = ConsentSamples.insertConsent(jdbc, account.userId, ConsentKind.TRAINING, AGREED_AT)
        val runId = UUID.randomUUID()

        val result = sync(account, item(objectMapper, runId, "start", start(TUESDAY, training, training))).single()

        assertEquals(BatchItemStatus.REJECTED, result.status)
        assertEquals("CONSENT_REFERENCE_INVALID", result.error?.error?.code)
        assertEquals(
            "aiConsentId",
            result.error
                ?.error
                ?.details
                ?.get("field"),
        )
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM runs WHERE id = ?", Int::class.java, runId))
    }

    @Test
    fun `다른 계정의 run은 판단하지 않는다`() {
        val account = createAccount()
        val other = createAccount()
        val ai = ConsentSamples.insertConsent(jdbc, other.userId, ConsentKind.AI_FEEDBACK, AGREED_AT)
        val runId = UUID.randomUUID()
        sync(other, item(objectMapper, runId, "start", start(TUESDAY, ai, null)))

        assertTrue(policy.decide(other.userId, runId, ConsentKind.AI_FEEDBACK).allowed)
        assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.RUN_NOT_FOUND)
    }

    private fun create(
        kind: ConsentKind,
        agreedObservedAt: Instant?,
        textVersion: String = ConsentSamples.SEED_VERSION,
    ) = ConsentCreate(UUID.randomUUID(), kind, textVersion, agreedObservedAt)

    private fun start(
        startedAt: Instant,
        aiConsentId: UUID?,
        trainingConsentId: UUID?,
    ) = RunSamples.start(startedAt = startedAt).copy(aiConsentId = aiConsentId, trainingConsentId = trainingConsentId)

    private fun sync(
        account: TestAccount,
        vararg items: com.fasterxml.jackson.databind.node.ObjectNode,
    ): List<BatchItemResult> {
        val body = objectMapper.treeToValue(batch(objectMapper, *items), RunBatch::class.java)
        return runSync.sync(account.userId, body, "test").results
    }

    private fun assertDenied(
        account: TestAccount,
        runId: UUID,
        kind: ConsentKind,
        denial: ConsentDenial,
    ) {
        val decision = policy.decide(account.userId, runId, kind)
        assertFalse(decision.allowed, "$kind 전송이 허용됐다")
        assertEquals(denial, decision.denial)
    }

    private fun storedConsentId(
        runId: UUID,
        field: String,
    ): String? = jdbc.queryForObject("SELECT start_snapshot ->> ? FROM runs WHERE id = ?", String::class.java, field, runId)

    private fun runRow(runId: UUID): Map<String, Any?> =
        jdbc.queryForMap("SELECT revision, start_snapshot::text, report::text, updated_at FROM runs WHERE id = ?", runId)

    @TestConfiguration
    class Config {
        @Bean
        @Primary
        fun mutableClock() = MutableClock(NOW)
    }

    companion object {
        private val NOW: Instant = Instant.parse("2026-11-02T00:00:00Z")
        private val AGREED_AT: Instant = Instant.parse("2026-10-20T00:00:00Z")

        // 서울 기준 화 07:00, 수 12:00, 목 07:00
        private val TUESDAY: Instant = Instant.parse("2026-10-26T22:00:00Z")
        private val WEDNESDAY_NOON: Instant = Instant.parse("2026-10-28T03:00:00Z")
        private val THURSDAY: Instant = Instant.parse("2026-10-28T22:00:00Z")
        private const val V2 = "1.1.0"
        private val V2_EFFECTIVE_AT: Instant = Instant.parse("2026-10-27T12:00:00Z")
    }
}
