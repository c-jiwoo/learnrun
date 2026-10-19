package com.learnrun.stage

import com.fasterxml.jackson.databind.JsonNode
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.sync.ChangeEntityType
import com.learnrun.shared.sync.ChangeLogService
import com.learnrun.stage.FoundationSamples.applied
import com.learnrun.stage.FoundationSamples.awaiting
import com.learnrun.stage.FoundationSamples.firstStage
import com.learnrun.stage.FoundationSamples.measurement
import com.learnrun.stage.FoundationSamples.mutation
import com.learnrun.stage.FoundationSamples.reserved
import com.learnrun.stage.FoundationSamples.weeklyFrequencyChange
import com.learnrun.support.PostgresIntegrationTest
import com.learnrun.support.TestAccount
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.dao.DataAccessException
import org.springframework.test.web.servlet.MvcResult
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** T079: 기반 상태 동기화의 전이·이력·changeSeq·멱등을 실제 PostgreSQL에서 확인한다. */
class FoundationSyncIntegrationTest : PostgresIntegrationTest() {
    @Autowired
    private lateinit var changeLog: ChangeLogService

    @Autowired
    private lateinit var transactions: TransactionTemplate

    @Test
    fun `목표 변경 예약은 PENDING에서 APPLIED로 가고 profile에 반영된다`() {
        val account = createAccount()
        val change = weeklyFrequencyChange()
        sync(account, mutation(0, goalChanges = listOf(change)))

        val appliedAt = Instant.parse("2026-10-18T15:00:00Z") // 서울 10-19(월) 00:00
        val state = sync(account, mutation(1, goalChanges = listOf(change.copy(status = GoalChangeStatus.APPLIED, appliedAt = appliedAt))))

        assertEquals("APPLIED", state["goalChanges"][0]["status"].asText())
        assertEquals(
            4,
            jdbc.queryForObject("SELECT weekly_frequency FROM user_profiles WHERE user_id = ?", Int::class.java, account.userId),
        )
    }

    @Test
    fun `목표 변경 예약은 PENDING에서 CANCELLED로 가고 그 뒤에는 바꿀 수 없다`() {
        val account = createAccount()
        val change = weeklyFrequencyChange()
        sync(account, mutation(0, goalChanges = listOf(change)))
        val cancelled = change.copy(status = GoalChangeStatus.CANCELLED, cancelledAt = Instant.parse("2026-10-15T00:00:00Z"))
        sync(account, mutation(1, goalChanges = listOf(cancelled)))

        val reapplied =
            cancelled.copy(
                status = GoalChangeStatus.APPLIED,
                cancelledAt = null,
                appliedAt = Instant.parse("2026-10-19T00:00:00Z"),
            )
        val result = post(account, SYNC, mutation(2, goalChanges = listOf(reapplied)))

        assertEquals(422, result.response.status)
        assertEquals("GOAL_CHANGE_FINAL", json(result)["error"]["details"]["reason"].asText())
        assertEquals(
            3,
            jdbc.queryForObject("SELECT weekly_frequency FROM user_profiles WHERE user_id = ?", Int::class.java, account.userId),
        )
    }

    @Test
    fun `같은 항목 재변경은 이전 예약 취소와 새 예약을 함께 보내야 한다`() {
        val account = createAccount()
        val first = weeklyFrequencyChange(newValue = 4)
        sync(account, mutation(0, goalChanges = listOf(first)))

        val second = weeklyFrequencyChange(newValue = 5).copy(changedAt = Instant.parse("2026-10-14T05:00:00Z"))
        val rejected = post(account, SYNC, mutation(1, goalChanges = listOf(second)))
        assertEquals("DUPLICATE_PENDING", json(rejected)["error"]["details"]["reason"].asText())

        val cancelled = first.copy(status = GoalChangeStatus.CANCELLED, cancelledAt = Instant.parse("2026-10-14T04:00:00Z"))
        val state = sync(account, mutation(1, goalChanges = listOf(cancelled, second)))
        assertEquals(listOf("CANCELLED", "PENDING"), state["goalChanges"].map { it["status"].asText() })
    }

    @Test
    fun `첫 사다리 선택은 예약 APPLIED와 첫 stage를 한 번에 반영한다`() {
        val account = createAccount()
        val m = measurement(insertRun(account.userId))
        val reservation = awaiting(m.id)
        sync(account, mutation(0, measurements = listOf(m), ladderReservations = listOf(reservation)))

        val ladderId = UUID.randomUUID()
        val withoutStage = post(account, SYNC, mutation(1, ladderReservations = listOf(applied(reservation, ladderId))))
        assertEquals(422, withoutStage.response.status)
        assertEquals("INITIAL_STAGE_MISMATCH", json(withoutStage)["error"]["details"]["reason"].asText())
        assertEquals(0, count("stage_states", account))

        val state =
            sync(
                account,
                mutation(1, stage = firstStage(ladderId, m.id), ladderReservations = listOf(applied(reservation, ladderId))),
            )
        assertEquals("APPLIED", state["ladderReservations"][0]["status"].asText())
        assertEquals(ladderId.toString(), state["stage"]["ladderId"].asText())
        assertEquals(1, state["stage"]["currentStageNumber"].asInt())
    }

    @Test
    fun `stage만 따로 만들거나 판정 없이 승급할 수 없다`() {
        val account = createAccount()
        val m = measurement(insertRun(account.userId))
        val ladderId = UUID.randomUUID()
        val alone = post(account, SYNC, mutation(0, stage = firstStage(ladderId, m.id), measurements = listOf(m)))
        assertEquals("STAGE_CREATE", json(alone)["error"]["details"]["reason"].asText())

        val stage = firstStage(ladderId, m.id)
        sync(account, mutation(0, stage = stage, measurements = listOf(m), ladderReservations = listOf(applied(awaiting(m.id), ladderId))))
        val promoted = stage.copy(currentStageNumber = 2, reachedAt = Instant.parse("2026-10-20T00:00:00Z"))
        val arbitrary = post(account, SYNC, mutation(1, stage = promoted))
        assertEquals("PROMOTION_NOT_JUDGED", json(arbitrary)["error"]["details"]["reason"].asText())

        insertRun(
            account.userId,
            kind = "CHALLENGE",
            judgementStatus = "PASSED",
            judgementJson = """{"status":"PASSED","promotionApplied":true}""",
            challengeStageNumber = 2,
        )
        assertEquals(2, sync(account, mutation(1, stage = promoted))["stage"]["currentStageNumber"].asInt())
    }

    @Test
    fun `재측정 사다리는 RESERVED를 거쳐 교체 이력과 함께 적용되고 이력은 append-only다`() {
        val account = createAccount()
        val first = measurement(insertRun(account.userId))
        val ladderId = UUID.randomUUID()
        val stage = firstStage(ladderId, first.id)
        sync(
            account,
            mutation(0, stage = stage, measurements = listOf(first), ladderReservations = listOf(applied(awaiting(first.id), ladderId))),
        )

        val reRunId = insertRun(account.userId, startedAt = Instant.parse("2026-10-13T00:00:00Z"))
        val re = measurement(reRunId, type = MeasurementType.REASSESSMENT, estimatedTargetTimeMs = null)
        val waiting = awaiting(re.id, boundary = LadderBoundary.NEXT_STAGE_RUN)
        sync(account, mutation(1, measurements = listOf(re), ladderReservations = listOf(waiting)))
        val reservedRow = reserved(waiting)
        sync(account, mutation(2, ladderReservations = listOf(reservedRow)))
        // RESERVED 동안 기존 stage는 그대로다.
        assertEquals(ladderId.toString(), get(account, FOUNDATION).let { json(it) }["stage"]["ladderId"].asText())

        val newLadder = UUID.randomUUID()
        val appliedAt = Instant.parse("2026-10-19T01:00:00Z")
        val history =
            LadderHistory(
                id = UUID.randomUUID(),
                previousLadderId = ladderId,
                newLadderId = newLadder,
                reason = LadderReplacementReason.REASSESSMENT,
                referenceRunId = reRunId,
                goalChangeReservationId = null,
                selectedAt = reservedRow.selectedAt!!,
                appliedAt = appliedAt,
                appliedWeek = FoundationSamples.nextMonday,
                previousLastStageNumber = 1,
                newStartStageNumber = 2,
                newAxis = Axis.RECORD,
                newGoal = Goal(Axis.RECORD, distanceMeters = 5000.0),
            )
        val newStage =
            stage.copy(
                ladderId = newLadder,
                currentStageNumber = 2,
                firstStageNumber = 2,
                firstStageGoal = reservedRow.selectedFirstGoal!!,
                assessmentId = re.id,
                reachedAt = appliedAt,
            )
        val state =
            sync(
                account,
                mutation(
                    3,
                    stage = newStage,
                    ladderReservations = listOf(applied(reservedRow, newLadder, startStageNumber = 2, appliedAt = appliedAt)),
                    ladderHistory = listOf(history),
                ),
            )
        assertEquals(1, state["ladderHistory"].size())
        assertEquals(2, state["stage"]["firstStageNumber"].asInt())

        val edited =
            post(account, SYNC, mutation(4, ladderHistory = listOf(history.copy(previousLastStageNumber = 2, newStartStageNumber = 3))))
        assertEquals("HISTORY_APPEND_ONLY", json(edited)["error"]["details"]["reason"].asText())
        assertFailsWith<DataAccessException> {
            jdbc.update("UPDATE ladder_replacement_history SET new_start_stage_number = 9 WHERE id = ?", history.id)
        }
    }

    @Test
    fun `changeSeq는 계정마다 1부터 빈틈없이 늘고 동시에 써도 누락되지 않는다`() {
        val a = createAccount()
        val b = createAccount()
        sync(a, mutation(0, goalChanges = listOf(weeklyFrequencyChange())))
        sync(b, mutation(0, goalChanges = listOf(weeklyFrequencyChange())))

        val pool = Executors.newFixedThreadPool(8)
        try {
            val tasks =
                (1..20).map {
                    Callable {
                        transactions.execute {
                            changeLog.append(a.userId, ChangeEntityType.RUN, UUID.randomUUID(), 1, Instant.now())
                        }
                    }
                }
            pool.invokeAll(tasks).forEach { it.get() }
        } finally {
            pool.shutdown()
        }

        assertEquals((1L..21L).toList(), seqs(a))
        assertEquals(listOf(1L), seqs(b))
        // cursor 이후 조회는 순서대로 빠짐없이 이어진다.
        val firstPage = transactions.execute { changeLog.after(a.userId, 0, 10) }!!
        val secondPage = transactions.execute { changeLog.after(a.userId, firstPage.last().changeSeq, 100) }!!
        assertEquals((1L..21L).toList(), (firstPage + secondPage).map { it.changeSeq })
    }

    @Test
    fun `같은 mutationId 재전송은 원래 응답을 돌려주고 다시 반영하지 않는다`() {
        val account = createAccount()
        val body = mutation(0, goalChanges = listOf(weeklyFrequencyChange()))

        val first = post(account, SYNC, body)
        val again = post(account, SYNC, body)

        assertEquals(200, again.response.status)
        assertEquals(json(first), json(again))
        assertEquals(1, json(get(account, FOUNDATION))["revision"].asLong())
        assertEquals(1, count("sync_mutations", account))

        val different = post(account, SYNC, body.copy(goalChanges = listOf(weeklyFrequencyChange(newValue = 5))))
        assertEquals(409, different.response.status)
        assertEquals("MUTATION_CONFLICT", json(different)["error"]["code"].asText())
    }

    @Test
    fun `다른 계정의 측정 달리기는 참조할 수 없다`() {
        val owner = createAccount()
        val other = createAccount()
        val runId = insertRun(owner.userId)

        val result = post(other, SYNC, mutation(0, measurements = listOf(measurement(runId))))

        assertEquals(422, result.response.status)
        assertEquals("RUN_NOT_FOUND", json(result)["error"]["details"]["reason"].asText())
        assertTrue(json(get(other, FOUNDATION))["measurements"].isEmpty)
    }

    private fun sync(
        account: TestAccount,
        body: FoundationMutation,
    ): JsonNode {
        val result = post(account, SYNC, body)
        assertEquals(200, result.response.status, result.response.contentAsString)
        return json(result)
    }

    private fun seqs(account: TestAccount): List<Long> =
        jdbc.queryForList("SELECT change_seq FROM change_log WHERE user_id = ? ORDER BY change_seq", Long::class.java, account.userId)

    private fun count(
        table: String,
        account: TestAccount,
    ): Int = jdbc.queryForObject("SELECT count(*) FROM $table WHERE user_id = ?", Int::class.java, account.userId)!!

    private fun json(result: MvcResult): JsonNode = objectMapper.readTree(result.response.contentAsString)

    companion object {
        private const val SYNC = "/api/v1/me/foundation:sync"
        private const val FOUNDATION = "/api/v1/me/foundation"
    }
}
