package com.learnrun.app.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import com.learnrun.core.fixtures.fatigue.RunBackedFatigueEvaluationRepository
import com.learnrun.core.fixtures.report.FakeElevationRepository
import com.learnrun.feature.fatigue.FatigueContextLoader
import com.learnrun.feature.fatigue.FatigueFinalizerImpl
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.usecase.FinalizeOutcome
import com.learnrun.feature.report.usecase.FinalizeRunResultUseCase
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FatigueSignalFeedIntegrationTest {
    @Test
    fun `실제 007 구간과 runner가 008 신호의 열림 닫힘을 id당 한 번 반영한다`() =
        runTest {
            listOf(FatigueScenarios.cadenceDrop15Min(), FatigueScenarios.highHeartRate()).forEach { scenario ->
                val h = FatigueIntegrationHarness(this, interval = true)
                try {
                    h.start()
                    h.seconds(
                        (
                            h.plan.segments
                                .first()
                                .plannedMs / 1000
                        ).toInt() + 10,
                    )
                    assertEquals(
                        IntervalKind.FAST,
                        h.segments.current.value
                            ?.kind,
                    )
                    val generated =
                        FatigueEngine
                            .replay(scenario.run, scenario.context())
                            .signals
                            .first {
                                it.kind == FatigueSignalKind.FATIGUE || it.kind == FatigueSignalKind.OVERLOAD
                            }.copy(startedAt = h.clock.now(), endedAt = null)
                    h.feed.publish(h.context.runId, generated)
                    runCurrent()
                    h.feed.publish(h.context.runId, generated.copy(endedAt = h.clock.now()))
                    runCurrent()
                    h.seconds(1)
                    val run = h.finish()
                    assertEquals(2, h.external.count { it.id == generated.id })
                    val adjustment = requireNotNull(run.tracking.intervalSummary).adjustments.single()
                    assertEquals(generated.id, adjustment.signalId)
                    assertEquals(generated.kind.name, adjustment.reason.name)
                    assertTrue(h.segments.current.value == null, "종료한 구간 읽기 정리")
                } finally {
                    h.close()
                }
            }
        }

    @Test
    fun `실제 009 종료는 DEM GAP 다음에 008을 한 번 마감하고 저장 신호로 추천을 억제한다`() =
        runTest {
            val scenario = FatigueScenarios.cadenceDrop15Min()
            val clock = FatigueScenarios.clock()
            val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(65))
            val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(65))
            val live = FatigueEngine.replay(scenario.run, scenario.context()).signals
            assertTrue(live.isNotEmpty())
            val run =
                scenario.run.copy(
                    report = null,
                    supplementedGroups = emptySet(),
                    tracking = scenario.run.tracking.copy(fatigueSignals = live.map { it.copy(endedAt = null) }),
                )
            assertTrue(runs.restore(run) is DomainResult.Success)
            profiles.patch(ProfilePatch(experience = Patch.Set(scenario.profile.experience)))
            val calls = mutableListOf<String>()
            val recording =
                object : RunRepository by runs {
                    override suspend fun supplementTracking(
                        id: com.learnrun.core.domain.model.RunId,
                        supplement: TrackingSupplement,
                    ): DomainResult<Unit> {
                        val result = runs.supplementTracking(id, supplement)
                        if (result is DomainResult.Success && supplement is TrackingSupplement.Gap) calls += "gap"
                        return result
                    }
                }
            val real =
                FatigueFinalizerImpl(
                    recording,
                    RunBackedFatigueEvaluationRepository(recording),
                    FatigueContextLoader(recording, profiles),
                    clock,
                )
            val finalizer =
                object : FatigueFinalizer by real {
                    override suspend fun finish(runId: com.learnrun.core.domain.model.RunId): DomainResult<FatigueEvaluation> {
                        assertTrue(TrackingSupplementGroup.GAP in runs.observe(runId).first()!!.supplementedGroups)
                        calls += "fatigue"
                        return real.finish(runId)
                    }
                }
            val elevation = FakeElevationRepository().apply { behavior = FakeElevationRepository.Behavior.Slope(30.0, 0.0) }
            val finalize =
                FinalizeRunResultUseCase(
                    recording,
                    WatchReceiptStatus { true },
                    elevation,
                    finalizer,
                    ReportJudgementEngine(clock, ReportRules()),
                    FinalReportWriter { id, report, _ ->
                        calls += "report"
                        runs.supplementReport(id, report)
                    },
                    StageJudgementRequest { calls += "judgement" },
                    StoredGapSource { DomainResult.Success(null) },
                    ReportRuleSet.Default,
                )
            assertTrue(finalize(run.id, ReportEntry.FINISH) is FinalizeOutcome.Finalized)
            assertEquals(listOf("gap", "fatigue", "report", "judgement"), calls)
            val saved = runs.observe(run.id).first()!!
            assertNotNull(saved.tracking.fatigueEvaluation)
            assertTrue(saved.tracking.fatigueSignals.any { it.kind == FatigueSignalKind.FATIGUE })
            val recommendation = saved.report!!.recommendation!!
            assertEquals(RecommendationKind.MAINTENANCE, recommendation.kind)
            assertTrue(requireNotNull(recommendation.reason).contains("FATIGUE_SIGNAL"))
            assertEquals(FinalizeOutcome.AlreadyFinalized, finalize(run.id, ReportEntry.FINISH))
            assertEquals(1, calls.count { it == "fatigue" })
        }
}
