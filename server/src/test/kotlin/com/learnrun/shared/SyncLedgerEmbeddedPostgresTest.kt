package com.learnrun.shared

import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.sync.ChangeEntityType
import com.learnrun.shared.sync.ChangeLogService
import com.learnrun.shared.sync.MutationLedger
import com.learnrun.support.EmbeddedPostgresSupport
import com.learnrun.support.TestObjectMapper
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** T081 멱등 처리·changeSeq 발급을 Docker 없이 실제 PostgreSQL 16(embedded)에서 확인한다. */
class SyncLedgerEmbeddedPostgresTest {
    private val dataSource = EmbeddedPostgresSupport.migratedDatabase()
    private val jdbc = JdbcTemplate(dataSource)
    private val tx = TransactionTemplate(DataSourceTransactionManager(dataSource))
    private val changeLog = ChangeLogService(jdbc)
    private val ledger = MutationLedger(jdbc, TestObjectMapper.instance, changeLog, Clock.systemUTC())

    data class Ack(
        val value: Int,
    )

    data class Body(
        val n: Int,
        val tags: Map<String, Int>,
    )

    @Test
    fun `같은 mutation은 원래 응답을 돌려주고 다시 실행하지 않는다`() {
        val user = newUser()
        val mutationId = UUID.randomUUID()
        var runs = 0
        val apply = {
            runs++
            Ack(runs)
        }

        val first = tx.execute { ledger.execute(user, mutationId, "scope", Body(1, mapOf("b" to 2, "a" to 1)), Ack::class.java, apply) }!!
        val second = tx.execute { ledger.execute(user, mutationId, "scope", Body(1, mapOf("a" to 1, "b" to 2)), Ack::class.java, apply) }!!

        assertFalse(first.duplicate)
        assertTrue(second.duplicate)
        assertEquals(Ack(1), second.response)
        assertEquals(1, runs)
    }

    @Test
    fun `같은 mutationId에 다른 body나 다른 endpoint면 409다`() {
        val user = newUser()
        val mutationId = UUID.randomUUID()
        tx.execute { ledger.execute(user, mutationId, "scope", Body(1, emptyMap()), Ack::class.java) { Ack(1) } }

        val differentBody =
            assertFailsWith<ConflictException> {
                tx.execute { ledger.execute(user, mutationId, "scope", Body(2, emptyMap()), Ack::class.java) { Ack(2) } }
            }
        assertEquals("MUTATION_CONFLICT", differentBody.code)
        assertFailsWith<ConflictException> {
            tx.execute { ledger.execute(user, mutationId, "other", Body(1, emptyMap()), Ack::class.java) { Ack(1) } }
        }
        // 다른 계정은 같은 mutationId를 따로 쓴다.
        val other = newUser()
        assertFalse(tx.execute { ledger.execute(other, mutationId, "scope", Body(9, emptyMap()), Ack::class.java) { Ack(9) } }!!.duplicate)
    }

    @Test
    fun `적용이 실패하면 기록과 changeSeq가 함께 롤백된다`() {
        val user = newUser()
        val mutationId = UUID.randomUUID()

        assertFailsWith<IllegalStateException> {
            tx.execute {
                ledger.execute(user, mutationId, "scope", Body(1, emptyMap()), Ack::class.java) {
                    changeLog.append(user, ChangeEntityType.FOUNDATION, user, 1, Instant.now())
                    error("boom")
                }
            }
        }

        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM sync_mutations", Int::class.java))
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM change_log", Int::class.java))
        val retried = tx.execute { ledger.execute(user, mutationId, "scope", Body(1, emptyMap()), Ack::class.java) { Ack(7) } }!!
        assertEquals(Ack(7), retried.response)
    }

    @Test
    fun `동시에 발급해도 계정별 changeSeq는 1부터 빈틈없고 계정끼리 섞이지 않는다`() {
        val a = newUser()
        val b = newUser()
        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks =
                (1..40).map { i ->
                    Callable {
                        tx.execute { changeLog.append(if (i % 4 == 0) b else a, ChangeEntityType.RUN, UUID.randomUUID(), 1, Instant.now()) }
                    }
                }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdown()
        }

        assertEquals((1L..30L).toList(), seqs(a))
        assertEquals((1L..10L).toList(), seqs(b))
        val page = tx.execute { changeLog.after(a, 25, 100) }!!
        assertEquals((26L..30L).toList(), page.map { it.changeSeq })
    }

    @Test
    fun `트랜잭션 밖에서는 쓰지 못한다`() {
        assertFailsWith<IllegalStateException> { changeLog.append(newUser(), ChangeEntityType.RUN, UUID.randomUUID(), 1, Instant.now()) }
    }

    private fun seqs(user: UUID): List<Long> =
        jdbc.queryForList("SELECT change_seq FROM change_log WHERE user_id = ? ORDER BY change_seq", Long::class.java, user)

    private fun newUser(): UUID {
        val id = UUID.randomUUID()
        jdbc.update(
            """
            INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
            VALUES (?, 'GOOGLE', ?, '러너', now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
            """.trimIndent(),
            id,
            "sub-$id",
        )
        return id
    }
}
