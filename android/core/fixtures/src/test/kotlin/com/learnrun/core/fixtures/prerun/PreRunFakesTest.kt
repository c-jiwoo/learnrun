package com.learnrun.core.fixtures.prerun

import app.cash.turbine.test
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchPrepEnvelope
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.core.fixtures.watch.FakeWatchPrepSender
import com.learnrun.core.fixtures.watch.FakeWatchStatusProvider
import com.learnrun.core.fixtures.watch.WatchScenarios
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class PreRunFakesTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
    private val resolve = ResolveRunSelection()

    @Nested
    inner class TodayPlan {
        private val plan = PreRunPlans.ready(bundle)

        @Test
        fun `주 3회 현재 5단계 표본은 이번 주 첫 번째 기록 유지로 열린다`() {
            assertEquals(StageReadiness.READY, plan.readiness)
            assertEquals(5, plan.currentStageNumber)
            assertEquals(0, plan.completedRuns)
            assertEquals(RunSelection(RunSlotKind.MAINTENANCE), plan.defaultSelection)
            assertEquals(1..5, plan.selectableStages)
        }

        @Test
        fun `004 선택 규칙이 현재·낮은 단계·도전을 그대로 받아들인다`() {
            val current = resolve(plan, RunSelection(RunSlotKind.MAINTENANCE)).getOrNull()
            val lower = resolve(plan, RunSelection(RunSlotKind.MAINTENANCE, StageSelection.Lower(4))).getOrNull()
            val challenge = resolve(plan, RunSelection(RunSlotKind.CHALLENGE)).getOrNull()

            assertEquals(5 to 5, current?.let { it.currentStageNumber to it.selectedStageNumber })
            assertEquals(5 to 4, lower?.let { it.currentStageNumber to it.selectedStageNumber })
            assertEquals(6, challenge?.challengeStageNumber)
        }

        @Test
        fun `잠긴 계획은 선택을 STAGE_NOT_READY로 막고 Reader는 바뀐 계획을 보낸다`() =
            runTest {
                val reader = FakeTodayRunPlanReader(plan)
                val locked = PreRunPlans.locked(StageReadiness.NEEDS_FIRST_ASSESSMENT)

                reader.observe().test {
                    assertEquals(plan, awaitItem())
                    reader.emit(locked)
                    assertEquals(locked, awaitItem())
                }
                val error = resolve(locked, RunSelection(RunSlotKind.MAINTENANCE)).errorOrNull() as? DomainError.Validation
                assertEquals("STAGE_NOT_READY", error?.code)
            }
    }

    @Nested
    inner class RunSession {
        private val controller = FakeRunSessionController(SeededIdGenerator(7))
        private val request = RunStartRequest(TrackingStarts.maintenance25Min(runId = TrackingStarts.RUN_ID).copy(runId = null))

        @Test
        fun `시작 요청을 남기고 진행 중 run이 있으면 다시 시작하지 못한다`() =
            runTest {
                val first = controller.start(request)
                val second = controller.start(request)

                assertTrue(first is DomainResult.Success)
                assertEquals(first.getOrNull(), controller.activeRunId)
                val error = second.errorOrNull() as? DomainError.Validation
                assertEquals(ValidationCodes.NOT_ALLOWED, error?.code)
                assertEquals("runSession", error?.field)
                assertEquals(listOf(request, request), controller.startRequests)
            }

        @Test
        fun `정한 실패 결과를 돌려주고 run을 열지 않는다`() =
            runTest {
                controller.enqueueStartResult(DomainResult.Failure(DomainError.Validation("SELECTION_STALE")))

                val result = controller.start(request)

                assertEquals("SELECTION_STALE", (result.errorOrNull() as? DomainError.Validation)?.code)
                assertNull(controller.activeRunId)
                assertTrue(controller.start(request) is DomainResult.Success)
            }

        @Test
        fun `종료하면 다시 시작할 수 있다`() =
            runTest {
                controller.start(request)
                controller.finish()

                assertNull(controller.activeRunId)
                assertTrue(controller.start(request) is DomainResult.Success)
            }
    }

    @Nested
    inner class Location {
        private val location = FakeLocationUpdates()

        @Test
        fun `구독하는 동안만 fix를 받고 구독을 끊으면 구독 수가 0이다`() =
            runTest(UnconfinedTestDispatcher()) {
                val fix = FakeLocationUpdates.fix(accuracyMeters = 15.0, elapsedRealtimeNanos = 1_000_000_000L)
                assertFalse(location.emit(fix))

                val received = mutableListOf<Double>()
                val job = launch { location.fixes().collect { received += it.accuracyMeters } }
                assertEquals(1, location.fixSubscribers.value)
                assertTrue(location.emit(fix))
                job.cancel()

                assertEquals(listOf(15.0), received)
                assertEquals(0, location.fixSubscribers.value)
            }

        @Test
        fun `위치 서비스 상태는 지금 값을 먼저 내고 바뀌면 다시 낸다`() =
            runTest {
                location.availability().test {
                    assertEquals(LocationAvailability.AVAILABLE, awaitItem())
                    location.setAvailability(LocationAvailability.OFF)
                    assertEquals(LocationAvailability.OFF, awaitItem())
                }
            }
    }

    @Nested
    inner class Watch {
        @Test
        fun `005는 013 Fake로 방식 잠금 상태와 워치 준비 전달을 확인한다`() =
            runTest {
                val status = FakeWatchStatusProvider(WatchStatus.NO_PERMISSION)
                val sender = FakeWatchPrepSender(clock)
                val prep = WatchScenarios.watchPrep()

                assertFalse(status.observe().first().canUseWatchModes)
                assertTrue(sender.send(prep.request, prep.snapshot) is DomainResult.Success)
                val sent = sender.calls.single()
                assertEquals(RunMode.WATCH, sent.request.start.mode)
                assertTrue(WatchPrepEnvelope.of(prep.request, prep.snapshot, clock.now()) is DomainResult.Success)
            }
    }
}
