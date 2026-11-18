package com.learnrun.core.data.records

import androidx.paging.PagingSource
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.records.RecordVerdict
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordsListDaoTest {
    private lateinit var account: TestAccount
    private val owner = RecordsScenarios.OWNER

    @Before fun setUp() {
        account = TestAccount.open(owner)
    }

    @After fun tearDown() = account.close()

    @Test fun `LIST_ORDER uses startedAt then id and never duplicates joins or resends`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.LIST_ORDER)
            account.db.seedRecords(fixture)
            val original = fixture.foundation.runs.last()
            val tied = original.copy(id = Id(UUID(0, 999)))
            account.db.runDao().upsertRun(tied.toAggregate().run)
            account.db.runDao().upsertAggregate(original.toAggregate())
            val active = tied.toAggregate().run.let { it.copy(id = "active", tracking = it.tracking.copy(endedAt = null)) }
            account.db.runDao().upsertRun(active)
            fixture.otherUser.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val expected =
                (fixture.foundation.runs + tied)
                    .filter { it.tracking.endedAt != null }
                    .sortedWith(
                        compareByDescending<RunRecord> { it.startedAt }.thenByDescending {
                            it.id
                                .toString()
                        },
                    )
            val items = page().map { it.toDomain() }
            assertEquals(expected.map { it.id }, items.map { it.runId })
            expected.zip(items).forEach { (run, item) ->
                assertEquals(run.startedAt, item.startedAt)
                assertEquals(run.start.zoneId, item.zoneId)
            }
        }

    @Test fun `NOT_UPLOADED includes each sync state once and excludes active records`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.NOT_UPLOADED)
            val base =
                fixture.foundation.runs
                    .last()
                    .toAggregate()
                    .run
            SyncState.entries.forEachIndexed { index, state ->
                account.db.runDao().upsertRun(base.copy(id = UUID(0, index.toLong() + 100).toString(), syncState = state))
            }
            val rows = page().map { it.toDomain() }
            assertEquals(SyncState.entries.size, rows.size)
            assertEquals(SyncState.entries.size - 1, rows.count { it.notUploaded })
            assertEquals(1, rows.count { !it.notUploaded })
        }

    @Test fun `NEW_RESULT seen is owner scoped insert or ignore and only completed runs qualify`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.NEW_RESULT)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val seen = ResultSeenRepositoryImpl(account.databases, RecordsScenarios.clock())
            assertTrue(run.id in seen.observeNewResultIds().first())
            seen.markSeen(run.id, ViewOrigin.RECORD_DETAIL)
            val first = account.db.runResultViewDao().get(owner.toString(), run.id.toString())!!
            seen.markSeen(run.id, ViewOrigin.RESTORE)
            assertEquals(first, account.db.runResultViewDao().get(owner.toString(), run.id.toString()))
            assertFalse(run.id in seen.observeNewResultIds().first())
            val foreign = fixture.otherUser.runs.last()
            account.db.runDao().upsertAggregate(foreign.toAggregate())
            seen.markSeen(foreign.id, ViewOrigin.RECORD_DETAIL)
            assertNull(account.db.runResultViewDao().get(foreign.userId.toString(), foreign.id.toString()))
            val active = run.toAggregate().run.let { it.copy(id = "active", tracking = it.tracking.copy(endedAt = null)) }
            account.db.runDao().upsertRun(active)
            assertFalse(
                "active" in
                    account.db
                        .runResultViewDao()
                        .observeNewResultIds(owner.toString())
                        .first(),
            )
        }

    @Test fun `LIST_ASSESSMENT preserves validity invalid reason and latest saved choice without fanout`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.INVALID_REASSESS)
            account.db.seedRecords(fixture)
            fixture.foundation.measurements.forEach { measurement ->
                val item = page().single { it.run.id == measurement.runId.toString() }.toDomain()
                assertEquals(measurement.valid, item.assessment!!.valid)
                assertEquals(measurement.invalidReason, item.assessment!!.invalidReason)
            }
            val selected = RecordsScenarios.generate(RecordsScenario.KEEP_LADDER)
            account.db.seedRecords(selected)
            val reservation = selected.foundation.ladderReservations.last()
            account.db.stageDao().upsertReservations(listOf(reservation.toEntity().copy(id = "extra-reservation")))
            val rows = page()
            assertEquals(rows.size, rows.map { it.run.id }.distinct().size)
            val measurement = selected.foundation.measurements.single { it.id == reservation.measurementId }
            assertEquals(
                reservation.choice,
                rows
                    .single { it.run.id == measurement.runId.toString() }
                    .toDomain()
                    .assessment!!
                    .ladderChoice,
            )
        }

    @Test fun `LIST_VERDICT matches result screen basis for each run kind`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            account.db.seedRecords(fixture)
            val base = fixture.foundation.runs.first { it.endedAt != null && it.report != null }
            val report = base.report!!

            fun variant(
                n: Long,
                kind: RunKind,
                status: JudgementStatus,
                passed: Boolean?,
                withReport: Boolean = true,
            ): RunRecord =
                base.copy(
                    id = Id(UUID(0, n)),
                    kind = kind,
                    report = if (withReport) report.copy(passed = passed) else null,
                    judgement = base.judgement.copy(status = status),
                )
            val runs =
                mapOf(
                    variant(1, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, passed = false) to RecordVerdict.FAILED,
                    variant(2, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, passed = true) to RecordVerdict.PASSED,
                    variant(3, RunKind.CHALLENGE, JudgementStatus.FAILED, passed = true) to RecordVerdict.FAILED,
                    variant(4, RunKind.CHALLENGE, JudgementStatus.PASSED, passed = true) to RecordVerdict.PASSED,
                    variant(5, RunKind.CHALLENGE, JudgementStatus.PENDING, passed = true) to RecordVerdict.PENDING,
                    variant(8, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, passed = null, withReport = false) to
                        RecordVerdict.PENDING,
                    variant(9, RunKind.ASSESSMENT, JudgementStatus.NOT_APPLICABLE, passed = null) to null,
                )
            runs.keys.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val items = page().map { it.toDomain() }.associateBy { it.runId }
            runs.forEach { (run, expected) -> assertEquals(run.kind.name, expected, items.getValue(run.id).verdict) }
        }

    @Test fun `LIST_PROMOTED reads 004 promotion only when it was applied`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            account.db.seedRecords(fixture)
            val base = fixture.foundation.runs.first { it.endedAt != null && it.report != null }

            fun variant(
                n: Long,
                kind: RunKind,
                status: JudgementStatus,
                promotionApplied: Boolean,
            ): RunRecord =
                base.copy(
                    id = Id(UUID(0, n)),
                    kind = kind,
                    judgement = base.judgement.copy(status = status, promotionApplied = promotionApplied),
                )
            val runs =
                mapOf(
                    variant(11, RunKind.CHALLENGE, JudgementStatus.PASSED, promotionApplied = true) to true,
                    variant(12, RunKind.CHALLENGE, JudgementStatus.PASSED, promotionApplied = false) to false,
                    variant(13, RunKind.CHALLENGE, JudgementStatus.FAILED, promotionApplied = false) to false,
                    variant(14, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, promotionApplied = false) to false,
                )
            runs.keys.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val items = page().map { it.toDomain() }.associateBy { it.runId }
            runs.forEach { (run, expected) -> assertEquals(run.id.toString(), expected, items.getValue(run.id).promoted) }
        }

    @Test fun `LIST_JOURNEY reads saved journey kind and stage number and keeps legacy runs without journey`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            account.db.seedRecords(fixture)
            val base = fixture.foundation.runs.first { it.endedAt != null && it.report != null }
            val extend =
                base.copy(
                    id = Id(UUID(0, 21)),
                    kind = RunKind.CHALLENGE,
                    start =
                        base.start.copy(
                            axis = Axis.DURATION,
                            journeyId = Id(UUID.fromString("7d0c6b2a-3f1e-4a5b-9c8d-1e2f3a4b5c6d")),
                            journeyKind = JourneyKind.EXTEND,
                            stageRuleVersion = "stage-2.0.0",
                            currentStageNumber = 2,
                            selectedStageNumber = 3,
                        ),
                )
            val legacy =
                base.copy(
                    id = Id(UUID(0, 22)),
                    start =
                        base.start.copy(
                            journeyId = null,
                            journeyKind = null,
                            stageRuleVersion = null,
                            currentStageNumber = 4,
                            selectedStageNumber = null,
                        ),
                )
            // S15P31E104-595: 기록 도전은 선택 스테이지가 당시 현재 스테이지다. 목록 번호는 도전 대상 스테이지다.
            val challenge =
                extend.copy(
                    id = Id(UUID(0, 23)),
                    start = extend.start.copy(currentStageNumber = 1, selectedStageNumber = 1, challengeStageNumber = 2),
                )
            listOf(extend, legacy, challenge).forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            val items = page().map { it.toDomain() }.associateBy { it.runId }
            assertEquals(JourneyKind.EXTEND, items.getValue(extend.id).journeyKind)
            assertEquals(3, items.getValue(extend.id).stageNumber)
            assertNull(items.getValue(legacy.id).journeyKind)
            assertEquals(4, items.getValue(legacy.id).stageNumber)
            assertEquals(2, items.getValue(challenge.id).stageNumber)
        }

    private suspend fun page(): List<RecordListRow> {
        val result =
            account.db
                .recordsDao()
                .pagedList(owner.toString())
                .load(PagingSource.LoadParams.Refresh(null, 30, false))
        return (result as PagingSource.LoadResult.Page<Int, RecordListRow>).data
    }
}
