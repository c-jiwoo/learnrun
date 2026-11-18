package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * GPS 끊김을 늦게 판정해도 저장 구간의 번호·시간 순서와 이미 저장한 구간 내용이 유지되어야 한다.
 * 정확도 나쁜 점의 속도로 멈춤을 판정하던 때(S15P31E104-602 전)는 멈춤보다 이른 끊김이 뒤에 붙었다.
 * 지금은 그 순서가 생기지 않아 역순 보정은 [TrackingSegmentsTest]가 보고, 여기서는 이미 저장한 시각 앞으로 소급한 끊김을 본다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineSegmentOrderTest {
    @Test
    fun `이미 저장한 멈춤 뒤에 저장 시각보다 이른 GPS 끊김을 추가해도 중간 저장과 종료가 성공한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val (h, runs) = delayedSignalLoss(backgroundScope)
            val stored = runs.observe(h.context.runId).first()!!.tracking
            assertEquals(listOf(TrackSegmentKind.STOPPED_EXCLUDED, TrackSegmentKind.SIGNAL_LOST), stored.segments.map { it.kind })
            assertEquals(listOf(0, 1), stored.segments.map { it.seq })
            assertEquals(h.context.startedAt.plusSeconds(1), stored.segments[0].startedAt)
            assertEquals(h.context.startedAt.plusMillis(5_500), stored.segments[1].startedAt)
            assertEquals(20_000L, stored.elapsedMs)

            h.store.failFinish = 1
            h.engine.finish(FinishReason.USER)
            assertTrue(!h.engine.finished)
            assertEquals(DomainResult.Success(Unit), h.engine.retryFinish())
            val finished = runs.observe(h.context.runId).first()!!.tracking
            assertEquals(DomainResult.Success(finished), finished.validate())
            assertEquals(stored.segments.map { it.startedAt }, finished.segments.map { it.startedAt })
            assertTrue(finished.segments.all { it.endedAt != null })
            assertNull(h.store.row)
        }

    @Test
    fun `종료 저장에 실패한 세션도 마지막 중간 저장의 모든 구간으로 복구한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val (h, runs) = delayedSignalLoss(backgroundScope)
            h.store.failFinish = 1
            h.engine.finish(FinishReason.USER)
            val recovery =
                RunRecovery(h.store, runs, null, mapOf("ASSESSMENT" to h.policy), h.clock, h.clock, TrackingRuleConfig.DEFAULT)
            val plan = recovery.assess() as RunRecovery.Plan.Close
            assertEquals(DomainResult.Success(Unit), recovery.close(plan.session, plan.reason))
            val finished = runs.observe(h.context.runId).first()!!.tracking
            assertEquals(DomainResult.Success(finished), finished.validate())
            assertEquals(listOf(TrackSegmentKind.STOPPED_EXCLUDED, TrackSegmentKind.SIGNAL_LOST), finished.segments.map { it.kind })
            assertEquals(2, finished.segments.size)
            assertNull(h.store.row)
        }

    private suspend fun delayedSignalLoss(scope: CoroutineScope): Pair<EngineHarness, InMemoryRunRepository> {
        val request = TrackingStarts.firstAssessment()
        val clock = ReplayClock()
        val runs = InMemoryRunRepository(TrackingStarts.RUN_ID, clock, SeededIdGenerator(372))
        assertEquals(DomainResult.Success(request.runId), runs.start(request))
        val h =
            EngineHarness(request, scope, policy = RecordingPolicy(), clock = clock, store = FakeRunSessionStore(runs))
        h.engine.begin()
        for (second in 1..20) {
            clock.advanceTo(second * EngineHarness.SECOND)
            // 5초까지는 정확한 선 점이라 1초부터 멈춤으로 5초에 판정한다. 그 뒤는 정확도 나쁜 점만 와서
            // 10초 중간 저장 뒤인 16초에 GPS 불량을 5.5초로 소급해 연다.
            val accuracy = if (second <= 5) 5.0 else 30.0
            h.engine.onLocation(LocationFix(second * EngineHarness.SECOND - EngineHarness.SECOND / 2, 37.0, 127.0, null, accuracy, 0.0))
            h.engine.tick()
            if (second == 10) {
                val before =
                    runs
                        .observe(h.context.runId)
                        .first()!!
                        .tracking.segments
                assertEquals(listOf(TrackSegmentKind.STOPPED_EXCLUDED), before.map { it.kind })
                assertEquals(0, before.single().seq)
            }
        }
        return h to runs
    }
}
