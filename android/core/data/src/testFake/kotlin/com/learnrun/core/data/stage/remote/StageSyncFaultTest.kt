package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.BatchItemResultDto
import com.learnrun.core.data.network.dto.BatchResultDto
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.network.dto.RunBatchDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.stage.room.StageMigrations
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.SyncReason
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.time.Duration
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageSyncFaultTest {
    @Test
    @Ignore("[1.6.0-보류] RECORD 축 전제(001 T220에서 새 RECORD 거절). 002 T170·004 T108 뒤 DISTANCE+목표 기록 여정으로 다시 씀")
    fun `crash recovery followed by genuine promotion keeps the sent guide body frozen`() =
        runTest {
            val fixture = StageSyncContractTest.Fixture(this)
            try {
                fixture.bootstrap()
                fixture.promote()
                val delegate = fixture.stageApi
                var sent: WeeklyRunGuideBatchDto? = null
                val crash =
                    object : StageApi by delegate {
                        override suspend fun syncWeeklyGuides(body: WeeklyRunGuideBatchDto): Response<BatchResultDto> {
                            val reply = delegate.syncWeeklyGuides(body)
                            assertEquals(
                                "APPLIED",
                                reply
                                    .body()!!
                                    .results
                                    .single()
                                    .status,
                            )
                            sent = body
                            throw CancellationException("process stopped after remote commit")
                        }
                    }
                try {
                    fixture.coordinator(stageTransport = crash).syncNow(SyncReason.MANUAL)
                    error("expected interrupted consumer")
                } catch (_: CancellationException) {
                    // 강제 종료 뒤 남은 SYNCING 행을 다음 실행에서 복구한다.
                }
                val request = requireNotNull(sent)
                fixture.account.db
                    .outboxDao()
                    .recoverSyncing()
                fixture.promote()
                val guides = fixture.account.outbox().filter { it.section == StageSyncHandler.GUIDE }
                assertEquals(2, guides.size)
                val frozen = guides.single { it.mutationId == request.mutationId.toString() }
                assertEquals(request, NetworkJson.json.decodeFromString(WeeklyRunGuideBatchDto.serializer(), frozen.payload))
                assertTrue(guides.any { it.mutationId != frozen.mutationId })
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(3, 2)
            } finally {
                fixture.account.close()
            }
        }

    @Test
    @Ignore("[1.6.0-보류] RECORD 축 전제(001 T220에서 새 RECORD 거절). 002 T170·004 T108 뒤 DISTANCE+목표 기록 여정으로 다시 씀")
    fun `promotion prerequisite revision conflict reaches pull merge and resumes foundation`() =
        runTest {
            val fixture = StageSyncContractTest.Fixture(this)
            try {
                fixture.bootstrap()
                val promoted = fixture.promote()
                fixture.promote()
                val delegate = fixture.api
                var conflicted = false
                val concurrentDevice =
                    object : FoundationApi by delegate {
                        override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> {
                            val report = body.items.firstOrNull { it.runId == promoted.value && it.section == RunSection.REPORT }
                            if (!conflicted && report != null) {
                                val committed = delegate.syncRuns(RunBatchDto.of(listOf(report.copy(mutationId = UUID.randomUUID()))))
                                assertEquals(
                                    "APPLIED",
                                    committed
                                        .body()!!
                                        .results
                                        .single()
                                        .status,
                                )
                                conflicted = true
                            }
                            return delegate.syncRuns(body)
                        }
                    }
                fixture.coordinator(concurrentDevice).syncNow(SyncReason.MANUAL)
                assertTrue(conflicted)
                fixture.assertSynchronized(3, 2)
            } finally {
                fixture.account.close()
            }
        }

    // S15P31E104-405: run 배치를 보낸 뒤 판정이 커밋되면 같은 전송의 guide가 그 판정보다 먼저 가서 서버가 영구 거절했다.
    @Test
    @Ignore("[1.6.0-보류] RECORD 축 전제(001 T220에서 새 RECORD 거절). 002 T170·004 T108 뒤 DISTANCE+목표 기록 여정으로 다시 씀")
    fun `judgement committed after the run batch is sent before the guide that recognizes it`() =
        runTest {
            val fixture = StageSyncContractTest.Fixture(this)
            try {
                fixture.bootstrap()
                val number = fixture.stateNumber()
                // 서버에는 start·tracking·report까지만 있고 판정은 아직 없다.
                val recognized = fixture.promote(finalize = false, kind = RunKind.MAINTENANCE)
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                // 다른 run을 보내는 동안 앞 run의 판정이 커밋된다(결과 확정이 전송과 겹친 경우).
                fixture.promote(finalize = false, kind = RunKind.MAINTENANCE)
                val delegate = fixture.api
                var finalized = false
                val overlapping =
                    object : FoundationApi by delegate {
                        override suspend fun syncRuns(body: RunBatchDto): Response<BatchResultDto> {
                            val reply = delegate.syncRuns(body)
                            if (!finalized) {
                                finalized = true
                                fixture.finalize(recognized)
                            }
                            return reply
                        }
                    }
                fixture.coordinator(overlapping).syncNow(SyncReason.MANUAL)
                assertTrue(finalized)
                fixture.assertSynchronized(number, 1)
            } finally {
                fixture.account.close()
            }
        }

    // S15P31E104-410: -405 수정 전에 거절돼 CONFLICT로 남은 guide는 같은 주의 새 guide를 막는다. 18→19 migration이 지우면 다시 보낸다.
    @Test
    @Ignore("[1.6.0-보류] RECORD 축 전제(001 T220에서 새 RECORD 거절). 002 T170·004 T108 뒤 DISTANCE+목표 기록 여정으로 다시 씀")
    fun `guide rejected before the -405 fix is resent after the 18 to 19 migration`() =
        runTest {
            val fixture = StageSyncContractTest.Fixture(this)
            try {
                fixture.bootstrap()
                val number = fixture.stateNumber()
                val recognized = fixture.promote(finalize = false, kind = RunKind.MAINTENANCE)
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                fixture.finalize(recognized)
                val delegate = fixture.stageApi
                val oldOrder =
                    object : StageApi by delegate {
                        override suspend fun syncWeeklyGuides(body: WeeklyRunGuideBatchDto): Response<BatchResultDto> =
                            Response.success(
                                BatchResultDto(
                                    listOf(
                                        BatchItemResultDto(
                                            body.mutationId,
                                            UUID.nameUUIDFromBytes(
                                                "weekly-run-guide:${fixture.account.userId}:${body.items.single().weekStart}".toByteArray(
                                                    Charsets.UTF_8,
                                                ),
                                            ),
                                            "REJECTED",
                                            null,
                                            null,
                                            null,
                                            ErrorDto(ErrorBodyDto("STAGE_RULE_VIOLATION", "스테이지 규칙과 맞지 않아요.", "stage-test")),
                                        ),
                                    ),
                                ),
                            )
                    }
                fixture.coordinator(stageTransport = oldOrder).syncNow(SyncReason.MANUAL)
                val stuck = fixture.account.outbox().single()
                assertEquals(StageSyncHandler.GUIDE to "REJECTED:STAGE_RULE_VIOLATION", stuck.section to stuck.lastError)
                // 막힌 행이 남아 있으면 정상 서버로 다시 동기화해도 그 주 guide가 올라가지 않는다.
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                assertEquals(listOf(stuck.mutationId), fixture.account.outbox().map { it.mutationId })

                StageMigrations.MIGRATION_18_19.migrate(fixture.account.db.openHelper.writableDatabase)
                fixture.coordinator().syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(number, 1)
            } finally {
                fixture.account.close()
            }
        }

    @Test
    @Ignore("[1.6.0-보류] RECORD 축 전제(001 T220에서 새 RECORD 거절). 002 T170·004 T108 뒤 DISTANCE+목표 기록 여정으로 다시 씀")
    fun `guide prerequisite rejection and committed ACK loss keep the same request across consumers`() =
        runTest {
            val fixture = StageSyncContractTest.Fixture(this)
            try {
                fixture.bootstrap()
                fixture.promote()
                val bodies = mutableListOf<WeeklyRunGuideBatchDto>()
                val delegate = fixture.stageApi
                val faults =
                    object : StageApi by delegate {
                        override suspend fun syncWeeklyGuides(body: WeeklyRunGuideBatchDto): Response<BatchResultDto> {
                            bodies += body
                            if (bodies.size == 1) {
                                val entity =
                                    UUID.nameUUIDFromBytes(
                                        "weekly-run-guide:${fixture.account.userId}:${body.items.single().weekStart}".toByteArray(
                                            Charsets.UTF_8,
                                        ),
                                    )
                                return Response.success(
                                    BatchResultDto(
                                        listOf(
                                            BatchItemResultDto(
                                                body.mutationId,
                                                entity,
                                                "REJECTED",
                                                null,
                                                null,
                                                null,
                                                ErrorDto(ErrorBodyDto("RUN_NOT_SYNCED", "Run prerequisite is unavailable", "stage-test")),
                                            ),
                                        ),
                                    ),
                                )
                            }
                            val reply = delegate.syncWeeklyGuides(body)
                            if (bodies.size == 2) {
                                assertTrue(reply.isSuccessful)
                                assertEquals(
                                    "APPLIED",
                                    reply
                                        .body()!!
                                        .results
                                        .single()
                                        .status,
                                )
                                throw IOException("guide response lost after commit")
                            }
                            return reply
                        }
                    }
                fixture.coordinator(stageTransport = faults).syncNow(SyncReason.MANUAL)
                assertEquals(
                    2,
                    fixture.api
                        .getFoundation()
                        .body()!!
                        .stage!!
                        .currentStageNumber,
                )
                assertTrue(fixture.account.outbox().any { it.section == StageSyncHandler.GUIDE && it.lastError == "RETRY:RUN_NOT_SYNCED" })
                fixture.coordinator(stageTransport = faults).syncNow(SyncReason.MANUAL)
                assertEquals(1, bodies.size)
                fixture.clock.advance(Duration.ofHours(2))
                fixture.coordinator(stageTransport = faults).syncNow(SyncReason.MANUAL)
                fixture.coordinator(stageTransport = faults).syncNow(SyncReason.MANUAL)
                fixture.assertSynchronized(2, 1)
                assertEquals(3, bodies.size)
                assertEquals(1, bodies.distinct().size)
            } finally {
                fixture.account.close()
            }
        }
}
