package com.learnrun.stage

import com.learnrun.shared.error.BusinessRuleException
import com.learnrun.stage.FoundationSamples.applied
import com.learnrun.stage.FoundationSamples.awaiting
import com.learnrun.stage.FoundationSamples.firstStage
import com.learnrun.stage.FoundationSamples.measurement
import com.learnrun.stage.FoundationSamples.mutation
import com.learnrun.stage.FoundationSamples.reserved
import com.learnrun.stage.FoundationSamples.weeklyFrequencyChange
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** DB 없이 기반 상태 전이 규칙(data-model 3·4·9~11절)을 확인한다. */
class FoundationTransitionsTest {
    private val assessmentRun = UUID.randomUUID()
    private val refs = FakeReferences(runs = mutableMapOf(assessmentRun to RunKind.ASSESSMENT))

    @Test
    fun `적용일은 변경 당시 시간대의 다음 주 월요일이고 월요일에 바꿔도 다음 월요일이다`() {
        val seoul = ZoneId.of("Asia/Seoul")
        assertEquals(LocalDate.parse("2026-10-19"), FoundationTransitions.effectiveOn(Instant.parse("2026-10-14T03:00:00Z"), seoul))
        // 서울 10-19(월) 08:00
        assertEquals(LocalDate.parse("2026-10-26"), FoundationTransitions.effectiveOn(Instant.parse("2026-10-18T23:00:00Z"), seoul))
        // UTC로는 일요일이지만 서울은 월요일
        assertEquals(
            LocalDate.parse("2026-10-19"),
            FoundationTransitions.effectiveOn(Instant.parse("2026-10-18T23:00:00Z"), ZoneId.of("UTC")),
        )
    }

    @Test
    fun `적용일이 다음 주 월요일이 아니면 거절한다`() {
        val change = weeklyFrequencyChange().copy(effectiveOn = LocalDate.parse("2026-10-26"))

        assertReason("EFFECTIVE_ON_MISMATCH") { plan(FoundationSnapshot.EMPTY, mutation(0, goalChanges = listOf(change))) }
    }

    @Test
    fun `PENDING 예약은 APPLIED로 가고 profile 반영 대상이 된다`() {
        val change = weeklyFrequencyChange()
        val before = FoundationSnapshot.EMPTY.copy(goalChanges = mapOf(change.id to change))
        val applied = change.copy(status = GoalChangeStatus.APPLIED, appliedAt = Instant.parse("2026-10-18T15:00:00Z"))

        val plan = plan(before, mutation(1, goalChanges = listOf(applied)))

        assertEquals(listOf(applied), plan.goalChangeUpdates)
        assertEquals(listOf(applied), plan.appliedGoalChanges)
    }

    @Test
    fun `적용일 전 적용과 취소된 예약 재적용과 예약 내용 수정은 거절한다`() {
        val change = weeklyFrequencyChange()
        val pending = FoundationSnapshot.EMPTY.copy(goalChanges = mapOf(change.id to change))
        val early = change.copy(status = GoalChangeStatus.APPLIED, appliedAt = Instant.parse("2026-10-18T14:59:59Z"))
        assertReason("APPLIED_TOO_EARLY") { plan(pending, mutation(1, goalChanges = listOf(early))) }

        val edited =
            change.copy(
                newValue =
                    com.fasterxml.jackson.databind.node
                        .IntNode(5),
            )
        assertReason("GOAL_CHANGE_IMMUTABLE") { plan(pending, mutation(1, goalChanges = listOf(edited))) }

        val cancelled = change.copy(status = GoalChangeStatus.CANCELLED, cancelledAt = Instant.parse("2026-10-15T00:00:00Z"))
        val after = FoundationSnapshot.EMPTY.copy(goalChanges = mapOf(change.id to cancelled))
        val reapplied = change.copy(status = GoalChangeStatus.APPLIED, appliedAt = Instant.parse("2026-10-19T00:00:00Z"))
        assertReason("GOAL_CHANGE_FINAL") { plan(after, mutation(2, goalChanges = listOf(reapplied))) }
    }

    @Test
    fun `같은 항목의 대기 예약은 하나만 둔다`() {
        val first = weeklyFrequencyChange()
        val before = FoundationSnapshot.EMPTY.copy(goalChanges = mapOf(first.id to first))

        assertReason("DUPLICATE_PENDING") { plan(before, mutation(1, goalChanges = listOf(weeklyFrequencyChange(newValue = 5)))) }

        val cancelled = first.copy(status = GoalChangeStatus.CANCELLED, cancelledAt = Instant.parse("2026-10-14T04:00:00Z"))
        val ok = plan(before, mutation(1, goalChanges = listOf(cancelled, weeklyFrequencyChange(newValue = 5))))
        assertEquals(1, ok.goalChangeInserts.size)
    }

    @Test
    fun `측정 결과는 측정 run이 있어야 하고 만든 뒤 바꿀 수 없다`() {
        assertReason("RUN_NOT_FOUND") { plan(FoundationSnapshot.EMPTY, mutation(0, measurements = listOf(measurement(UUID.randomUUID())))) }

        val m = measurement(assessmentRun)
        val before = FoundationSnapshot.EMPTY.copy(measurements = mapOf(m.id to m))
        assertReason("MEASUREMENT_IMMUTABLE") { plan(before, mutation(1, measurements = listOf(m.copy(distanceMeters = 1.0)))) }
        assertFalse(plan(before, mutation(1, measurements = listOf(m))).hasChanges)
    }

    @Test
    fun `무효 측정과 다른 축 측정에는 예상 기록을 둘 수 없다`() {
        val invalid = measurement(assessmentRun).copy(valid = false, perceivedExertion = null, invalidReason = "TOO_SHORT")
        assertReason("ESTIMATE_NOT_ALLOWED") { plan(FoundationSnapshot.EMPTY, mutation(0, measurements = listOf(invalid))) }
        val ok = plan(FoundationSnapshot.EMPTY, mutation(0, measurements = listOf(invalid.copy(estimatedTargetTimeMs = null))))
        assertNull(ok.measurementInserts.single().estimatedTargetTimeMs)
    }

    @Test
    fun `첫 사다리 적용은 첫 stage와 함께 와야 한다`() {
        val m = measurement(assessmentRun)
        val r = awaiting(m.id)
        val before = FoundationSnapshot.EMPTY.copy(measurements = mapOf(m.id to m), ladderReservations = mapOf(r.id to r))
        val ladderId = UUID.randomUUID()

        assertReason("INITIAL_STAGE_MISMATCH") { plan(before, mutation(1, ladderReservations = listOf(applied(r, ladderId)))) }
        assertReason("STAGE_CREATE") { plan(before, mutation(1, stage = firstStage(ladderId, m.id))) }

        val ok = plan(before, mutation(1, stage = firstStage(ladderId, m.id), ladderReservations = listOf(applied(r, ladderId))))
        assertTrue(ok.stageChanged)
        assertEquals(LadderReservationStatus.APPLIED, ok.reservationUpdates.single().status)
    }

    @Test
    fun `첫 측정 예약은 RESERVED나 KEEP을 거치지 않는다`() {
        val m = measurement(assessmentRun)
        val r = awaiting(m.id)
        val before = FoundationSnapshot.EMPTY.copy(measurements = mapOf(m.id to m), ladderReservations = mapOf(r.id to r))

        assertReason("RESERVATION_TRANSITION") { plan(before, mutation(1, ladderReservations = listOf(reserved(r)))) }
    }

    @Test
    fun `재측정 예약은 RESERVED 동안 stage를 바꾸지 않고 적용은 교체 이력과 함께 온다`() {
        val first = measurement(assessmentRun)
        val ladderId = UUID.randomUUID()
        val stage = firstStage(ladderId, first.id)
        val reRun = UUID.randomUUID().also { refs.runs[it] = RunKind.ASSESSMENT }
        val re = measurement(reRun, type = MeasurementType.REASSESSMENT)
        val waiting = awaiting(re.id, boundary = LadderBoundary.NEXT_STAGE_RUN)
        val reservedRow = reserved(waiting)
        val before =
            FoundationSnapshot.EMPTY.copy(
                stage = stage,
                measurements = mapOf(first.id to first, re.id to re),
                ladderReservations = mapOf(reservedRow.id to reservedRow),
            )
        val newLadder = UUID.randomUUID()
        val appliedRow = applied(reservedRow, newLadder, startStageNumber = 2)

        assertReason("REPLACEMENT_MISMATCH") { plan(before, mutation(3, ladderReservations = listOf(appliedRow))) }

        val history = replacement(ladderId, newLadder, reRun)
        val newStage = stage.copy(ladderId = newLadder, currentStageNumber = 2, firstStageNumber = 2, assessmentId = re.id)
        val ok = plan(before, mutation(3, stage = newStage, ladderReservations = listOf(appliedRow), ladderHistory = listOf(history)))
        assertEquals(listOf(history), ok.historyInserts)

        val after = before.copy(stage = newStage, ladderHistory = mapOf(history.id to history))
        assertReason("HISTORY_APPEND_ONLY") {
            plan(after, mutation(4, ladderHistory = listOf(history.copy(previousLastStageNumber = 2, newStartStageNumber = 3))))
        }
    }

    @Test
    fun `KEEP은 재측정에서만 고르고 KEPT는 다시 바꿀 수 없다`() {
        val reRun = UUID.randomUUID().also { refs.runs[it] = RunKind.ASSESSMENT }
        val re = measurement(reRun, type = MeasurementType.REASSESSMENT)
        val waiting = awaiting(re.id, boundary = LadderBoundary.NEXT_STAGE_RUN)
        val kept = reserved(waiting).copy(choice = LadderChoice.KEEP, status = LadderReservationStatus.KEPT)
        val before = FoundationSnapshot.EMPTY.copy(measurements = mapOf(re.id to re), ladderReservations = mapOf(waiting.id to waiting))

        assertEquals(listOf(kept), plan(before, mutation(1, ladderReservations = listOf(kept))).reservationUpdates)

        val afterKept = before.copy(ladderReservations = mapOf(kept.id to kept))
        assertReason("RESERVATION_TRANSITION") {
            plan(afterKept, mutation(2, ladderReservations = listOf(kept.copy(status = LadderReservationStatus.CANCELLED))))
        }
    }

    @Test
    fun `판정된 도전 없이 승급하거나 단계를 내리거나 건너뛸 수 없다`() {
        val m = measurement(assessmentRun)
        val stage = firstStage(UUID.randomUUID(), m.id)
        val before = FoundationSnapshot.EMPTY.copy(stage = stage, measurements = mapOf(m.id to m))
        val later = Instant.parse("2026-10-20T00:00:00Z")

        assertReason("PROMOTION_NOT_JUDGED") { plan(before, mutation(1, stage = stage.copy(currentStageNumber = 2, reachedAt = later))) }
        assertReason("STAGE_NUMBER") { plan(before, mutation(1, stage = stage.copy(currentStageNumber = 3, reachedAt = later))) }

        refs.promoted += 2
        assertTrue(plan(before, mutation(1, stage = stage.copy(currentStageNumber = 2, reachedAt = later))).stageChanged)
        // 주간 횟수처럼 단계와 무관한 값은 자유롭게 바뀐다.
        assertTrue(plan(before, mutation(1, stage = stage.copy(weeklyCompletedRuns = 2))).stageChanged)
    }

    @Test
    fun `다른 계정이 쓰는 id는 받지 않는다`() {
        val change = weeklyFrequencyChange()
        refs.foreign += change.id

        assertReason("ID_UNAVAILABLE") { plan(FoundationSnapshot.EMPTY, mutation(0, goalChanges = listOf(change))) }
    }

    private fun replacement(
        previous: UUID,
        next: UUID,
        runId: UUID,
    ) = LadderHistory(
        id = UUID.randomUUID(),
        previousLadderId = previous,
        newLadderId = next,
        reason = LadderReplacementReason.REASSESSMENT,
        referenceRunId = runId,
        goalChangeReservationId = null,
        selectedAt = FoundationSamples.selectedAt,
        appliedAt = FoundationSamples.selectedAt,
        appliedWeek = FoundationSamples.monday,
        previousLastStageNumber = 1,
        newStartStageNumber = 2,
        newAxis = com.learnrun.shared.model.Axis.RECORD,
        newGoal = FoundationSamples.recordGoal,
    )

    private fun plan(
        before: FoundationSnapshot,
        mutation: FoundationMutation,
    ) = FoundationTransitions.plan(before, mutation, refs)

    private fun assertReason(
        reason: String,
        block: () -> Unit,
    ) {
        val e = assertFailsWith<BusinessRuleException> { block() }
        assertEquals(422, e.status.value())
        assertEquals(reason, e.details["reason"])
    }

    private class FakeReferences(
        val runs: MutableMap<UUID, RunKind> = mutableMapOf(),
        val foreign: MutableSet<UUID> = mutableSetOf(),
        val promoted: MutableSet<Int> = mutableSetOf(),
    ) : FoundationReferences {
        override fun runKind(runId: UUID): RunKind? = runs[runId]

        override fun isForeignId(
            table: FoundationTable,
            id: UUID,
        ): Boolean = id in foreign

        override fun hasPromotedChallenge(stageNumber: Int): Boolean = stageNumber in promoted
    }
}
