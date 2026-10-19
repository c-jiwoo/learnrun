package com.learnrun.run

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.run.RunSamples.batch
import com.learnrun.run.RunSamples.item
import com.learnrun.shared.event.RunAreaApplied
import com.learnrun.shared.event.RunSection
import com.learnrun.stage.RunKind
import com.learnrun.support.EmbeddedPostgresIntegrationTest
import com.learnrun.support.TestAccount
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.test.web.servlet.MvcResult
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** T107: run 동기화의 갱신·보존·멱등·충돌·보충 묶음·계정 범위·이벤트를 실제 PostgreSQL 16(embedded)에서 확인한다. */
@Import(RunSyncIntegrationTest.EventConfig::class)
class RunSyncIntegrationTest : EmbeddedPostgresIntegrationTest() {
    @Autowired
    private lateinit var events: RecordedRunEvents

    @BeforeEach
    fun clearEvents() = events.clear()

    @Test
    fun `같은 runId는 영역을 갱신하고 다른 id는 시작 시각이 같아도 따로 보존한다`() {
        val account = createAccount()
        val a = UUID.randomUUID()
        val b = UUID.randomUUID()
        sync(account, item(objectMapper, a, "start", RunSamples.start()), item(objectMapper, b, "start", RunSamples.start()))

        sync(account, item(objectMapper, a, "tracking", RunSamples.tracking(endedAt = null, completed = null)))
        val updated = sync(account, item(objectMapper, a, "tracking", RunSamples.tracking(), baseRevision = 1)).single()

        assertEquals("APPLIED", updated["status"].asText())
        assertEquals(2, updated["sectionRevision"].asLong())
        assertEquals(3, updated["revision"].asLong())
        assertEquals(2, count(account))
        val row = jdbc.queryForMap("SELECT completed, ended_at, tracking_revision FROM runs WHERE id = ?", a)
        assertEquals(true, row["completed"])
        assertEquals(RunSamples.endedAt, (row["ended_at"] as java.sql.Timestamp).toInstant())
        assertEquals(2L, row["tracking_revision"])
    }

    @Test
    fun `같은 mutationId 재전송은 원래 ack를 주고 다른 body는 409다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        val mutationId = UUID.randomUUID()
        val first = sync(account, item(objectMapper, runId, "start", RunSamples.start(), mutationId = mutationId)).single()
        events.clear()

        val again = sync(account, item(objectMapper, runId, "start", RunSamples.start(), mutationId = mutationId)).single()
        assertEquals("DUPLICATE", again["status"].asText())
        assertEquals(first["revision"], again["revision"])
        assertEquals(first["updatedAt"], again["updatedAt"])

        val other = sync(account, item(objectMapper, runId, "start", RunSamples.start(weightKg = 70.0), mutationId = mutationId)).single()
        assertEquals("CONFLICT", other["status"].asText())
        assertEquals("MUTATION_CONFLICT", other["error"]["error"]["code"].asText())
        assertTrue(events.all.isEmpty(), "DUPLICATE·충돌은 이벤트를 내지 않는다")
    }

    @Test
    fun `오래된 영역 revision은 409이고 현재 revision을 알려 준다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        sync(account, item(objectMapper, runId, "start", RunSamples.start()))
        sync(account, item(objectMapper, runId, "report", RunSamples.report(passed = null)))

        val stale = sync(account, item(objectMapper, runId, "report", RunSamples.report(), baseRevision = 0)).single()

        assertEquals("CONFLICT", stale["status"].asText())
        assertEquals("REVISION_CONFLICT", stale["error"]["error"]["code"].asText())
        assertEquals(1, stale["error"]["error"]["details"]["currentRevision"].asLong())
        assertTrue(stale["revision"].isNull)
    }

    @Test
    fun `시작 snapshot 수정은 409이고 같은 값 재전송은 바꾸지 않는다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        sync(account, item(objectMapper, runId, "start", RunSamples.start()))
        events.clear()

        val same = sync(account, item(objectMapper, runId, "start", RunSamples.start())).single()
        assertEquals("APPLIED", same["status"].asText())
        assertEquals(1, same["revision"].asLong())

        val changed = sync(account, item(objectMapper, runId, "start", RunSamples.start(weightKg = 72.0))).single()
        assertEquals("CONFLICT", changed["status"].asText())
        assertEquals("START_IMMUTABLE", changed["error"]["error"]["details"]["reason"].asText())
        assertTrue(events.all.isEmpty())
    }

    @Test
    fun `확정 판정과 승급은 덮어쓸 수 없다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        sync(account, item(objectMapper, runId, "start", RunSamples.start(kind = RunKind.CHALLENGE)))
        sync(account, item(objectMapper, runId, "judgement", RunSamples.judgement(JudgementStatus.PENDING)))
        sync(account, item(objectMapper, runId, "judgement", RunSamples.judgement(JudgementStatus.PASSED), baseRevision = 1))
        assertEquals("PASSED", judgementStatus(runId))

        val failed =
            sync(
                account,
                item(objectMapper, runId, "judgement", RunSamples.judgement(JudgementStatus.FAILED), baseRevision = 2),
            ).single()
        assertEquals("CONFLICT", failed["status"].asText())
        assertEquals("JUDGEMENT_FINALIZED", failed["error"]["error"]["details"]["reason"].asText())

        val promoted = RunSamples.judgement(JudgementStatus.PASSED, promotionApplied = true)
        assertEquals(
            "APPLIED",
            sync(account, item(objectMapper, runId, "judgement", promoted, baseRevision = 2)).single()["status"].asText(),
        )
        val reset =
            sync(
                account,
                item(objectMapper, runId, "judgement", RunSamples.judgement(JudgementStatus.PASSED), baseRevision = 3),
            ).single()
        assertEquals("PROMOTION_FINAL", reset["error"]["error"]["details"]["reason"].asText())
        assertEquals("PASSED", judgementStatus(runId))
    }

    @Test
    fun `유지 달리기는 승급을 반영할 수 없다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        sync(account, item(objectMapper, runId, "start", RunSamples.start()))

        val result =
            sync(
                account,
                item(objectMapper, runId, "judgement", RunSamples.judgement(JudgementStatus.PASSED, promotionApplied = true)),
            ).single()

        assertEquals("REJECTED", result["status"].asText())
        assertEquals("PROMOTION_NOT_ALLOWED", result["error"]["error"]["details"]["reason"].asText())
    }

    @Test
    fun `종료된 run의 tracking은 보충 묶음별로 한 번만 받고 묶음 밖 변경은 409다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        val ended = RunSamples.tracking()
        sync(account, item(objectMapper, runId, "start", RunSamples.start()), item(objectMapper, runId, "tracking", ended))

        val gap = ended.copy(gapSplits = (0 until 5).map { RunSamples.split(it, 350_000) })
        assertEquals("APPLIED", sync(account, item(objectMapper, runId, "tracking", gap, baseRevision = 1)).single()["status"].asText())
        assertEquals(listOf("GAP"), groups(runId))

        val gapAgain = gap.copy(gapSplits = (0 until 5).map { RunSamples.split(it, 340_000) })
        val second = sync(account, item(objectMapper, runId, "tracking", gapAgain, baseRevision = 2)).single()
        assertEquals("CONFLICT", second["status"].asText())
        assertEquals("SUPPLEMENT_ALREADY_APPLIED", second["error"]["error"]["details"]["reason"].asText())

        val outside = sync(account, item(objectMapper, runId, "tracking", gap.copy(distanceMeters = 5050.0), baseRevision = 2)).single()
        assertEquals("TRACKING_FINALIZED", outside["error"]["error"]["details"]["reason"].asText())

        val fatigue = gap.copy(fatigueSignals = listOf(RunSamples.fatigueSignal()), fatigueEvaluation = RunSamples.fatigueEvaluation())
        assertEquals("APPLIED", sync(account, item(objectMapper, runId, "tracking", fatigue, baseRevision = 2)).single()["status"].asText())
        assertEquals(listOf("FATIGUE", "GAP"), groups(runId).sorted())

        val fatigueAgain = fatigue.copy(fatigueEvaluation = RunSamples.fatigueEvaluation().copy(driftDetected = true))
        val third = sync(account, item(objectMapper, runId, "tracking", fatigueAgain, baseRevision = 3)).single()
        assertEquals("SUPPLEMENT_ALREADY_APPLIED", third["error"]["error"]["details"]["reason"].asText())
        assertEquals(3, json(get(account, RUNS))["items"][0]["sectionRevisions"]["tracking"].asLong())
    }

    @Test
    fun `다른 계정의 run은 보충할 수 없고 같은 id로 시작할 수도 없다`() {
        val owner = createAccount()
        val intruder = createAccount()
        val runId = UUID.randomUUID()
        sync(owner, item(objectMapper, runId, "start", RunSamples.start()))

        val results =
            sync(
                intruder,
                item(objectMapper, runId, "tracking", RunSamples.tracking()),
                item(objectMapper, runId, "start", RunSamples.start()),
                item(objectMapper, UUID.randomUUID(), "report", RunSamples.report()),
            )

        assertEquals(listOf("REJECTED", "REJECTED", "REJECTED"), results.map { it["status"].asText() })
        assertTrue(results.all { it["error"]["error"]["code"].asText() == "NOT_FOUND" })
        assertEquals(0, count(intruder))
        assertNull(jdbc.queryForObject("SELECT tracking::text FROM runs WHERE id = ?", String::class.java, runId))
    }

    @Test
    fun `항목별 트랜잭션이라 일부가 실패해도 나머지는 반영된다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()

        val results =
            sync(
                account,
                item(objectMapper, runId, "start", RunSamples.start()),
                item(objectMapper, runId, "report", RunSamples.report(), baseRevision = 5),
                item(objectMapper, runId, "tracking", RunSamples.tracking()),
            )

        assertEquals(listOf("APPLIED", "CONFLICT", "APPLIED"), results.map { it["status"].asText() })
        assertEquals(2, results[2]["revision"].asLong())
    }

    @Test
    fun `항목 커밋 뒤 RunAreaApplied를 한 번씩 내고 DUPLICATE·충돌은 내지 않는다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        val startItem = item(objectMapper, runId, "start", RunSamples.start())
        sync(account, startItem, item(objectMapper, runId, "tracking", RunSamples.tracking()))

        assertEquals(
            listOf(RunSection.START to 1L, RunSection.TRACKING to 2L),
            events.all.map { it.section to it.revision },
        )
        assertTrue(events.all.all { it.userId == account.userId && it.runId == runId })

        events.clear()
        sync(account, startItem, item(objectMapper, runId, "tracking", RunSamples.tracking(), baseRevision = 0))
        assertTrue(events.all.isEmpty())
    }

    @Test
    fun `시작 체크인은 check_ins에, 보고 칼로리와 목표 거리 실측은 하위 표에 남긴다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        sync(account, item(objectMapper, runId, "start", RunSamples.start()), item(objectMapper, runId, "report", RunSamples.report()))

        val checkIn = jdbc.queryForMap("SELECT pain, pain_areas::text AS areas, fatigue FROM check_ins WHERE run_id = ?", runId)
        assertEquals("{KNEE}", checkIn["areas"])
        assertEquals(2, checkIn["fatigue"])
        assertEquals(
            330.0,
            jdbc.queryForObject("SELECT calories_kcal FROM run_calorie_estimates WHERE run_id = ?", Double::class.java, runId),
        )
        assertEquals(
            1,
            jdbc.queryForObject("SELECT count(*) FROM run_target_distance_measurements WHERE run_id = ?", Int::class.java, runId),
        )
    }

    @Test
    fun `보고의 확정 값은 null로 되돌리거나 바꿀 수 없고 비어 있던 값만 채운다`() {
        val account = createAccount()
        val runId = UUID.randomUUID()
        sync(
            account,
            item(objectMapper, runId, "start", RunSamples.start()),
            item(objectMapper, runId, "report", RunSamples.report(gapSource = null)),
        )

        val filled =
            sync(
                account,
                item(objectMapper, runId, "report", RunSamples.report(gapSource = GapSource.DEM), baseRevision = 1),
            ).single()
        assertEquals("APPLIED", filled["status"].asText())
        val reset =
            sync(
                account,
                item(objectMapper, runId, "report", RunSamples.report(passed = null, gapSource = GapSource.DEM), baseRevision = 2),
            ).single()
        assertEquals("CONFLICT", reset["status"].asText())
        assertEquals("REPORT_FINALIZED", reset["error"]["error"]["details"]["reason"].asText())
    }

    private fun sync(
        account: TestAccount,
        vararg items: ObjectNode,
    ): List<JsonNode> {
        val result = post(account, SYNC, batch(objectMapper, *items))
        assertEquals(200, result.response.status, result.response.contentAsString)
        return json(result)["results"].toList()
    }

    private fun count(account: TestAccount): Int =
        jdbc.queryForObject("SELECT count(*) FROM runs WHERE user_id = ?", Int::class.java, account.userId)!!

    private fun judgementStatus(runId: UUID): String =
        jdbc.queryForObject("SELECT judgement_status FROM runs WHERE id = ?", String::class.java, runId)!!

    private fun groups(runId: UUID): List<String> =
        jdbc.queryForList("SELECT unnest(supplemented_groups) FROM runs WHERE id = ?", String::class.java, runId)

    private fun json(result: MvcResult): JsonNode = objectMapper.readTree(result.response.contentAsString)

    class RecordedRunEvents {
        val all = CopyOnWriteArrayList<RunAreaApplied>()

        fun clear() = all.clear()

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
        fun on(event: RunAreaApplied) {
            all += event
        }
    }

    @TestConfiguration
    class EventConfig {
        @Bean
        fun recordedRunEvents() = RecordedRunEvents()
    }

    companion object {
        private const val SYNC = "/api/v1/me/runs:sync"
        private const val RUNS = "/api/v1/me/runs"
    }
}
