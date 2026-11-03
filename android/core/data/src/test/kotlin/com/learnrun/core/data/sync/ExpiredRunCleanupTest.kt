package com.learnrun.core.data.sync

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.SectionRevisionsDto
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toStartDto
import com.learnrun.core.data.report.RunUploadHoldEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.tracking.toEntity
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunWarnings
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// T180. 서버가 만료로 표시한 미종료 run(T179)을 변경분 수신에서 어떻게 다루는지 본다. ChangePuller를 직접 부른다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExpiredRunCleanupTest {
    private val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(11)
    private val expiredAt: Instant = RunFixtures.START.plusSeconds(86_401)
    private lateinit var account: TestAccount
    private lateinit var runs: RunRepositoryImpl
    private lateinit var puller: ChangePuller

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        puller = ChangePuller(outbox) { }
    }

    @After
    fun tearDown() = account.close()

    private suspend fun pull(vararg items: RunDto) {
        val result = puller.pull(account.db, account.userId) { RunPageResult.Loaded(RunPageDto(items.toList(), "next", hasMore = false)) }
        assertFalse(result.failed)
    }

    private suspend fun local(id: RunId): RunRecord? = runs.observe(id).first()

    @Test
    fun `보낼 outbox 행이 없으면 만료된 미종료 run과 딸린 행을 지운다`() =
        runTest {
            val run = RunFixtures.freshAssessmentRun(RunFixtures.runId(2))
            pull(run.toServerDto())
            assertNotNull(local(run.id))
            account.db.runUploadHoldDao().insert(RunUploadHoldEntity(run.id.toString(), clock.now()))

            pull(run.toServerDto(expiredAt = expiredAt, revision = 5))

            assertNull(local(run.id))
            assertFalse(account.db.runUploadHoldDao().exists(run.id.toString()))
            assertNull(account.db.runDao().getAggregate(run.id.toString()))
        }

    @Test
    fun `다른 계정 run이 섞인 페이지는 저장하지 않고 cursor도 남기지 않는다`() =
        runTest {
            val own = RunFixtures.freshAssessmentRun(RunFixtures.runId(4)).toServerDto()
            val foreign = RunFixtures.freshAssessmentRun(RunFixtures.runId(5)).toServerDto().copy(userId = java.util.UUID.randomUUID())

            val result =
                puller.pull(account.db, account.userId) { RunPageResult.Loaded(RunPageDto(listOf(own, foreign), "next", hasMore = false)) }

            assertTrue(result.failed)
            assertNull(local(RunFixtures.runId(4)))
            assertNull(local(RunFixtures.runId(5)))
            assertNull(
                account.db.syncCursorDao().get(account.userId.toString(), com.learnrun.core.data.db.entity.SyncCursorEntity.STREAM_RUNS),
            )
        }

    @Test
    fun `처음 받는 run이 만료된 미종료 run이면 저장하지 않는다`() =
        runTest {
            val run = RunFixtures.freshAssessmentRun(RunFixtures.runId(3))

            pull(run.toServerDto(expiredAt = expiredAt))

            assertNull(local(run.id))
        }

    @Test
    fun `보낼 outbox 행이 있으면 지우지 않고 그대로 둔다`() =
        runTest {
            val runId = RepositoryFixtures.WATCH_RUN_ID
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, RepositoryFixtures.finished())
            val pending = account.outbox()
            val record = local(runId)!!

            // 서버에는 시작 영역만 있고 만료로 표시돼 있다. 종료 tracking은 아직 이 기기에서 보내지 않았다.
            pull(record.toServerDto(withTracking = false, expiredAt = expiredAt))

            val kept = local(runId)
            assertNotNull(kept)
            assertEquals(record.tracking.endedAt, kept!!.tracking.endedAt)
            // 서버가 이미 가진 START 행은 평소 병합대로 정리되고, 아직 보내지 않은 tracking 행은 남는다.
            val tracking = pending.filter { it.section == "tracking" }.map { it.mutationId }
            assertTrue(tracking.isNotEmpty())
            assertTrue(account.outbox().map { it.mutationId }.containsAll(tracking))
        }

    @Test
    fun `이 기기에서 이미 종료된 run은 보낼 행이 없어도 지우지 않는다`() =
        runTest {
            val runId = RepositoryFixtures.WATCH_RUN_ID
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            runs.finish(runId, RepositoryFixtures.finished())
            val record = local(runId)!!
            // outbox가 비어 있어도(예: 다른 경로로 정리됨) 로컬 종료 기록은 서버 만료 표시 하나로 지우지 않는다.
            account.outbox().forEach { account.db.outboxDao().delete(it.mutationId) }

            pull(record.toServerDto(withTracking = false, expiredAt = expiredAt))

            assertEquals(record.tracking.endedAt, local(runId)?.tracking?.endedAt)
        }

    @Test
    fun `종료된 run은 expiredAt이 와도 지우지 않는다`() =
        runTest {
            val run = RunFixtures.fullIntervalRun(RunFixtures.runId(1))

            pull(run.toServerDto(expiredAt = expiredAt))

            assertEquals(run.tracking.endedAt, local(run.id)?.tracking?.endedAt)
        }

    @Test
    fun `이 기기에서 진행 중인 달리기는 보낼 행이 없어도 지우지 않는다`() =
        runTest {
            val runId = RepositoryFixtures.WATCH_RUN_ID
            runs.start(RepositoryFixtures.maintenanceStart(runId = runId))
            account.db.runSessionDao().insert(session(runId).toEntity())
            // START는 이미 보내 ack를 받았다.
            account.outbox().forEach { account.db.outboxDao().delete(it.mutationId) }
            val record = local(runId)!!

            pull(record.toServerDto(withTracking = false, expiredAt = expiredAt))

            assertNotNull(local(runId))
            assertNotNull(account.db.runSessionDao().get(runId.toString()))
        }

    private fun RunRecord.toServerDto(
        withTracking: Boolean = true,
        expiredAt: Instant? = null,
        revision: Long = 4,
    ): RunDto =
        RunDto(
            id = id.value,
            userId = userId.value,
            contractVersion = NetworkJson.CONTRACT_VERSION,
            start = toStartDto(),
            tracking = if (withTracking) tracking.toDto() else null,
            report = report?.toDto(),
            judgement = judgement.toDto(),
            sectionRevisions = SectionRevisionsDto(1, if (withTracking) 1 else 0, if (report != null) 1 else 0, 1),
            revision = revision,
            updatedAt = startedAt,
            expiredAt = expiredAt,
        )

    private fun session(runId: RunId): RunSessionRecord =
        RunSessionRecord(
            runId = runId,
            policy = RunPolicyKey.STAGE,
            kind = RunKind.MAINTENANCE,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            pausedAt = null,
            autoPauseEnabled = true,
            startedAt = RunFixtures.START,
            startElapsedNanos = 0,
            bootCount = 1,
            lastCheckpointAt = RunFixtures.START,
            lastCheckpointElapsedNanos = 0,
            elapsedMs = 0,
            movingMs = 0,
            distanceMeters = 0.0,
            currentContinuousMs = 0,
            maxContinuousMovingMs = 0,
            durationGoalAchieved = false,
            goalCompletedAt = null,
            nextSplitIndex = 0,
            lastPointSeq = -1,
            lastCadenceSeq = -1,
            lastHeartRateSeq = -1,
            lastSegmentSeq = -1,
            stepCounterBase = null,
            cadenceSource = null,
            paceCoachState = null,
            metronome = MetronomeSetting(false, 170, MetronomeTargetSource.DEFAULT, false),
            policyState = null,
            warnings = RunWarnings(),
            ruleVersion = "tracking-1",
        )
}
