package com.learnrun.app.simulator

import com.learnrun.app.simulator.storage.StageLadderJson
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.report.FatigueSectionMapper
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.ShortRunPolicy
import com.learnrun.core.domain.report.coaching.ImprovementHintProvider
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.report.paceCriteriaMet
import com.learnrun.core.domain.stage.ResultLevelGuide
import com.learnrun.core.domain.stage.ResultLevelRule
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.RunBackedFatigueEvaluationRepository
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.feature.fatigue.FatigueContextLoader
import com.learnrun.feature.fatigue.FatigueFinalizerImpl
import com.learnrun.feature.report.usecase.RecommendationUpdates
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * 결과별 시나리오(FR-039)를 harness로 돌린 뒤 결과 화면이 보여 줄 값을 앱 종료 처리와 같은 순서로 계산한다.
 * 008 마감(`FatigueFinalizerImpl`) → 009 판정(`ReportJudgementEngine`, 앱 바인딩과 같은 008 고칠 점 힌트) →
 * 004 판정 반영 뒤 상태로 결과 수준 안내(`ResultLevelRule`) → 안내를 넣은 추천(`RecommendationUpdates`).
 * GAP은 DEM 없이 기기 고도로 만들고(시뮬레이터 반영 모드와 같다), 004 판정은 기록 도전 통과면 도전 단계로 올린 상태로 대신한다.
 */
object ResultOutcomeEvaluator {
    data class Outcome(
        val passed: Boolean?,
        val skipped: JudgementSkippedReason?,
        val inRangeTimeRatio: Double?,
        val splitPaceCv: Double?,
        val improvement: ImprovementKind,
        val level: ResultLevelGuide,
        val recommendation: Recommendation,
        val heldAsShort: Boolean,
        val fatigueSignals: Int,
        val movingMs: Long,
    )

    private val rules = ReportRules.from(ReportRuleSet.Default)

    fun evaluate(scenario: Scenario): Outcome =
        runBlocking {
            val harness = SimulationHarness(scenario).run()
            check(harness.engine.finished) { "${scenario.scenarioId}: 종료 명령으로 끝나야 한다" }
            val tracking = harness.store.finished.single()
            val live = harness.fatigueSignals.map { it.second.copy(endedAt = null) }
            val start = (SimulatorStart.record(scenario, harness.runId, SimulationHarness.USER_ID) as DomainResult.Success).value
            val clock = FixedClock(tracking.endedAt!!, scenario.clock.zoneId)
            val ids = SeededIdGenerator(scenario.seed)
            val runs = InMemoryRunRepository(SimulationHarness.USER_ID, clock, ids)
            val profiles = InMemoryProfileRepository(SimulationHarness.USER_ID, clock, ids)
            seedProfile(scenario, profiles)
            val ended = start.copy(tracking = tracking.copy(fatigueSignals = tracking.fatigueSignals.ifEmpty { live }))
            check(runs.restore(ended) is DomainResult.Success)

            // 008 마감: 열린 신호를 닫고 피로 판정 요약을 저장한다.
            val evaluations = RunBackedFatigueEvaluationRepository(runs)
            val fatigue = FatigueFinalizerImpl(runs, evaluations, FatigueContextLoader(runs, profiles), clock).finish(ended.id)
            val evaluation = (fatigue as? DomainResult.Success)?.value
            val finalized = runs.observe(ended.id).first()!!

            val engine =
                ReportJudgementEngine(
                    clock,
                    rules,
                    improvementHintProvider = ImprovementHintProvider(FatigueSectionMapper::improvementHint),
                )
            val result = engine.evaluate(finalized, evaluation, elevation = null)
            val status =
                when (result.passed) {
                    true -> JudgementStatus.PASSED
                    false -> JudgementStatus.FAILED
                    null -> JudgementStatus.PENDING
                }
            val judged =
                finalized.copy(
                    report = ReportRecordMapper.toReport(result),
                    judgement =
                        if (status == JudgementStatus.PENDING) {
                            Judgement.initial()
                        } else {
                            Judgement(status, clock.now(), promotionApplied = false, stageRunRecognized = true)
                        },
                )
            val level = levelGuide(scenario, judged)
            val report = RecommendationUpdates.recalculated(judged, rules, level) ?: judged.report!!
            Outcome(
                passed = result.passed,
                skipped = result.judgementSkippedReason,
                inRangeTimeRatio = result.inRangeTimeRatio,
                splitPaceCv = result.splitPaceCv,
                improvement = result.improvement.kind,
                level = level,
                recommendation = report.recommendation!!,
                heldAsShort = ShortRunPolicy.shouldHold(judged.kind, judged.tracking),
                fatigueSignals = finalized.tracking.fatigueSignals.size,
                movingMs = tracking.movingMs,
            )
        }

    private suspend fun seedProfile(
        scenario: Scenario,
        profiles: InMemoryProfileRepository,
    ) {
        val json = scenario.initialData["profile"] as? JsonObject ?: return
        val view = NetworkJson.json.decodeFromJsonElement(ProfileViewDto.serializer(), json)
        val profile = (view.toDomain(accountHint = null, currentYear = scenario.clock.startedAt.year) as DomainResult.Success).value.profile
        profiles.patch(ProfilePatch(experience = Patch.Set(profile.experience), birthYear = Patch.Set(profile.birthYear)))
    }

    // 004가 판정을 반영한 뒤의 상태로 계산한다. 기록 도전을 통과했으면 도전 단계가 새 현재 단계다.
    private fun levelGuide(
        scenario: Scenario,
        run: com.learnrun.core.domain.model.run.RunRecord,
    ): ResultLevelGuide {
        val stage = scenario.initialData.getValue("stage").jsonObject
        val foundation =
            (
                NetworkJson.json
                    .decodeFromJsonElement(FoundationStateDto.serializer(), stage.getValue("foundation"))
                    .toDomain(SimulationHarness.USER_ID) as DomainResult.Success
            ).value
        val ladder =
            (
                StageLadderJson.decode(
                    (stage.getValue("ladders") as JsonArray).single(),
                    SimulationHarness.USER_ID,
                    run.startedAt,
                ) as DomainResult.Success
            ).value
        val state =
            foundation.stage!!.let {
                if (run.kind == RunKind.CHALLENGE &&
                    run.report?.passed == true
                ) {
                    it.copy(currentStageNumber = run.start.challengeStageNumber!!)
                } else {
                    it
                }
            }
        return ResultLevelRule().evaluate(ladder, state, run, run.paceCriteriaMet(rules))
    }
}
