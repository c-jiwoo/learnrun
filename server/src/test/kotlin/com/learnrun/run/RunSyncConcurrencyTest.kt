package com.learnrun.run

import com.fasterxml.jackson.databind.node.ObjectNode
import com.learnrun.run.RunSamples.batch
import com.learnrun.run.RunSamples.item
import com.learnrun.support.EmbeddedPostgresIntegrationTest
import com.learnrun.support.TestAccount
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/** 같은 run에 동시에 들어온 mutation이 서로를 덮지 않고, 동시 start가 batch 전체를 500으로 만들지 않는지 본다. */
@Import(RunSyncConcurrencyTest.VerifierConfig::class)
class RunSyncConcurrencyTest : EmbeddedPostgresIntegrationTest() {
    @Autowired
    private lateinit var syncService: RunSyncService

    @Autowired
    private lateinit var gate: StartGate

    @AfterEach
    fun closeGate() {
        gate.barrier = null
    }

    @Test
    fun `같은 계정이 같은 baseRevision으로 동시에 보내면 하나만 반영되고 나머지는 409다`() {
        val account = createAccount()
        repeat(5) {
            val runId = UUID.randomUUID()
            sync(account, item(objectMapper, runId, "start", RunSamples.start()))

            val results =
                concurrently(
                    { sync(account, item(objectMapper, runId, "report", RunSamples.report(passed = null))) },
                    { sync(account, item(objectMapper, runId, "report", RunSamples.report(passed = null, gapSource = null))) },
                ).flatten()

            assertEquals(listOf(BatchItemStatus.APPLIED, BatchItemStatus.CONFLICT), results.map { it.status }.sorted())
            assertEquals(1L, jdbc.queryForObject("SELECT report_revision FROM runs WHERE id = ?", Long::class.java, runId))
        }
    }

    @Test
    fun `다른 계정이 같은 runId로 동시에 start하면 한쪽은 항목 결과로 거절된다`() {
        val owner = createAccount()
        val intruder = createAccount()
        val runId = UUID.randomUUID()
        // 두 요청 모두 run이 없다고 읽은 뒤에 INSERT하도록 verifier에서 맞춘다.
        gate.barrier = CyclicBarrier(2)

        val results =
            concurrently(
                { sync(owner, item(objectMapper, runId, "start", RunSamples.start())) },
                { sync(intruder, item(objectMapper, runId, "start", RunSamples.start())) },
            ).flatten()

        assertEquals(listOf(BatchItemStatus.APPLIED, BatchItemStatus.REJECTED), results.map { it.status }.sorted())
        assertEquals(
            "NOT_FOUND",
            results
                .single { it.status == BatchItemStatus.REJECTED }
                .error!!
                .error.code,
        )
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM runs WHERE id = ?", Int::class.java, runId))
    }

    private fun sync(
        account: TestAccount,
        vararg items: ObjectNode,
    ): List<BatchItemResult> =
        syncService.sync(account.userId, objectMapper.treeToValue(batch(objectMapper, *items), RunBatch::class.java), "trace").results

    private fun <T> concurrently(vararg tasks: () -> T): List<T> {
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

    class StartGate : RunStartVerifier {
        @Volatile
        var barrier: CyclicBarrier? = null

        override fun verify(
            userId: UUID,
            runId: UUID,
            start: RunStart,
        ) {
            barrier?.await(10, TimeUnit.SECONDS)
        }
    }

    @TestConfiguration
    class VerifierConfig {
        @Bean
        fun startGate() = StartGate()
    }
}
