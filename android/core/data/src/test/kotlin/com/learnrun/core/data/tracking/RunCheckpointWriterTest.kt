package com.learnrun.core.data.tracking

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.tracking.RunSessionState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// T013: 10초 중간 저장은 추가분만 한 트랜잭션으로 쓰고, 실패하면 run과 세션 행을 같이 되돌린다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RunCheckpointWriterTest {
    private lateinit var store: TrackingStore

    @Before
    fun setUp() {
        store = TrackingStore()
    }

    @After
    fun tearDown() = store.close()

    @Test
    fun `연속 거리와 최장 거리는 run과 세션에 함께 저장된다`() =
        runTest {
            val base =
                com.learnrun.core.fixtures.tracking.TrackingStarts
                    .distance5Km()
            val request =
                base.copy(
                    startSnapshot =
                        base.startSnapshot!!.copy(
                            journeyId = com.learnrun.core.fixtures.tracking.TrackingStarts.LADDER_ID,
                            journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                            stageRuleVersion = "stage-2.0.0",
                            targetDistanceMeters = 5000.0,
                        ),
                )
            val started = store.runs.start(request)
            assertTrue("run 시작 결과: $started", started is DomainResult.Success)
            val runId = (started as DomainResult.Success).value
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            val patch = store.patch(0..9).copy(maxContinuousMovingMs = null, durationGoalAchieved = null, maxContinuousDistanceMeters = 5.0)
            val session =
                store.session(runId, 10_000).copy(
                    currentContinuousDistanceMeters = 3.0,
                    maxContinuousDistanceMeters = 5.0,
                )
            assertEquals(DomainResult.Success(Unit), store.writer.checkpoint(session, patch))
            assertEquals(3.0, store.writer.active()!!.currentContinuousDistanceMeters)
            assertEquals(5.0, store.writer.active()!!.maxContinuousDistanceMeters)
            assertEquals(
                5.0,
                store.runs
                    .observe(runId)
                    .first()!!
                    .tracking.maxContinuousDistanceMeters,
            )
        }

    @Test
    fun `추가된 점만 저장하고 저장한 마지막 seq를 세션에 남긴다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())

            assertEquals(DomainResult.Success(Unit), store.writer.checkpoint(store.session(runId, 10_000), store.patch(0..9)))
            // 엔진이 지난 점을 다시 넣어 보내도 seq 0~9는 다시 쓰지 않는다.
            assertEquals(DomainResult.Success(Unit), store.writer.checkpoint(store.session(runId, 20_000), store.patch(5..19)))

            val run = store.runs.observe(runId).first()!!
            assertEquals((0..19).toList(), run.tracking.routePoints.map { it.seq })
            assertEquals(20_000L, run.tracking.elapsedMs)
            val session = store.writer.active()!!
            assertEquals(19, session.lastPointSeq)
            assertEquals(20_000L, session.elapsedMs)
        }

    @Test
    fun `한쪽 쓰기가 실패하면 run과 세션 행을 모두 되돌린다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            store.writer.checkpoint(store.session(runId, 10_000), store.patch(0..9))
            store.account.failOn("run_route_points")

            val failed = store.writer.checkpoint(store.session(runId, 20_000), store.patch(10..19))

            assertTrue((failed as DomainResult.Failure).error is DomainError.Unavailable)
            val run = store.runs.observe(runId).first()!!
            assertEquals((0..9).toList(), run.tracking.routePoints.map { it.seq })
            assertEquals(10_000L, run.tracking.elapsedMs)
            assertEquals(9, store.writer.active()!!.lastPointSeq)
            assertEquals(10_000L, store.writer.active()!!.elapsedMs)
        }

    @Test
    fun `세션 행만 바꿀 때는 run을 건드리지 않는다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            val outboxBefore = store.account.outbox().size

            store.writer.checkpoint(
                store.session(runId, 3_000).copy(warnings = store.session(runId).warnings.copy(batteryLow = true)),
                null,
            )

            assertEquals(
                true,
                store.writer
                    .active()!!
                    .warnings.batteryLow,
            )
            assertEquals(outboxBefore, store.account.outbox().size)
        }

    @Test
    fun `확정이 잠시 실패하면 FINISHING으로 남기고 다음 시도에 확정한다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            store.account.failOn("outbox")

            val failed = store.writer.finish(store.session(runId, 30_000), store.finished(runId))

            assertTrue((failed as DomainResult.Failure).error is DomainError.Unavailable)
            assertEquals(RunSessionState.FINISHING, store.writer.active()!!.state)

            store.account.clearFailures("outbox")
            assertEquals(DomainResult.Success(Unit), store.writer.finish(store.session(runId, 30_000), store.finished(runId)))
            assertNull(store.writer.active())
            val run = store.runs.observe(runId).first()!!
            assertTrue(run.tracking.endedAt != null)
        }

    @Test
    fun `종료 검증이 실패해도 저장한 진행분과 복구 행을 남기고 수정된 값으로 확정한다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            store.writer.checkpoint(store.session(runId, 10_000), store.patch(0..9))
            val noEnd =
                TrackingResult(
                    store.runs
                        .observe(runId)
                        .first()!!
                        .tracking
                        .copy(endedAt = null),
                )

            val failed = store.writer.finish(store.session(runId, 30_000), noEnd)

            val error = (failed as DomainResult.Failure).error as DomainError.Validation
            assertEquals(ValidationCodes.REQUIRED, error.code)
            val pending = store.writer.active()!!
            assertEquals(RunSessionState.FINISHING, pending.state)
            // 실패한 종료 요청의 30초를 실제로 저장한 진행분인 것처럼 덮어쓰지 않는다.
            assertEquals(10_000L, pending.elapsedMs)
            assertEquals(9, pending.lastPointSeq)
            assertEquals(
                10_000L,
                store.runs
                    .observe(runId)
                    .first()!!
                    .tracking.elapsedMs,
            )
            assertTrue(
                store.runs
                    .observe(runId)
                    .first()!!
                    .inProgress,
            )

            assertEquals(DomainResult.Success(Unit), store.writer.finish(pending, store.finished(runId)))
            assertNull(store.writer.active())
            assertEquals(DomainResult.Success(Unit), store.writer.finish(pending, store.finished(runId)))
            assertNull(store.writer.active())
        }

    @Test
    fun `이미 확정된 run이면 확정을 건너뛰고 행만 지운다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            assertEquals(DomainResult.Success(Unit), store.runs.finish(runId, store.finished(runId)))

            assertEquals(DomainResult.Success(Unit), store.writer.finish(store.session(runId, 30_000), store.finished(runId)))
            assertNull(store.writer.active())
        }

    @Test
    fun `30분 동안 매번 001에는 새로 생긴 점만 넘긴다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            val sent = mutableListOf<List<Int>>()
            val recording =
                object : RunRepository by store.runs {
                    override suspend fun appendTracking(
                        id: RunId,
                        patch: TrackingPatch,
                    ): DomainResult<Unit> {
                        sent += patch.routePoints.map { it.seq }
                        return store.runs.appendTracking(id, patch)
                    }
                }
            val writer = RunCheckpointWriter(store.account.databases, recording, store.sync)

            // 엔진이 처음부터 지금까지 점을 모두 넣어 보내도 저장 1회에 넘기는 양은 10초치(10점)로 일정하다.
            (0 until 180).forEach { n ->
                writer.checkpoint(store.session(runId, (n + 1) * 10_000L), store.patch(0..(n * 10 + 9)))
            }

            assertEquals((0 until 180).map { n -> ((n * 10) until (n * 10 + 10)).toList() }, sent)
        }

    // 001 appendTracking 증분 저장(S15P31E104-296) 뒤에는 저장 1회 비용이 쌓인 점 수에 비례하지 않는다.
    // 이전에는 저장마다 하위 표 전체와 tracking outbox를 다시 써서 30분 뒤 p95가 146~247ms였다(2026-10-20 측정). 실기기 값은 T082가 잰다.
    @Test
    fun `1회 쓰기 p95는 50ms 이하다`() =
        runTest {
            val runId = store.startRun()
            store.account.db
                .runSessionDao()
                .insert(store.session(runId).toEntity())
            // 10초마다 10점씩, 30분(180회) 저장한다. 앞 10회는 JIT 예열로 뺀다.
            val durations =
                (0 until 180)
                    .map { n ->
                        val seqs = (n * 10) until (n * 10 + 10)
                        val started = System.nanoTime()
                        store.writer.checkpoint(store.session(runId, (n + 1) * 10_000L), store.patch(seqs.first..seqs.last))
                        (System.nanoTime() - started) / 1_000_000
                    }.drop(10)
                    .sorted()

            val p95 = durations[(durations.size * 95) / 100]
            assertTrue("p95 ${p95}ms", p95 <= 50)
        }
}
