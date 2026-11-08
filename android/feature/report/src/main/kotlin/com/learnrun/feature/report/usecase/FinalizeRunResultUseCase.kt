package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.report.FinalGap
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportResult
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ResultLevelGuideSource
import com.learnrun.core.domain.report.LevelBasis
import com.learnrun.core.domain.report.LevelBasisKind
import com.learnrun.core.domain.report.paceCriteriaMet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSampler
import com.learnrun.core.domain.report.gap.FinalGapResolver
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

/** [FinalizeRunResultUseCase] 결과. 결과 화면은 [Finalized]·[AlreadyFinalized]면 Room 값을 그리고, [AwaitingWatchData]면 "판정 중"을 보인다. */
sealed interface FinalizeOutcome {
    data class Finalized(
        val result: ReportResult,
    ) : FinalizeOutcome

    /** report가 이미 있다. 종료 처리를 다시 하지 않는다. */
    data object AlreadyFinalized : FinalizeOutcome

    /** "워치만" 기록의 013 수신이 끝나지 않았다. report를 쓰지 않았고 004는 `PENDING`이다. */
    data object AwaitingWatchData : FinalizeOutcome

    data class Failed(
        val error: DomainError,
    ) : FinalizeOutcome
}

/**
 * 종료 처리 순서(contracts/result-values.md, gap-elevation.md). [RunResultFinalizer]가 앱 범위에서 부른다.
 * 결과 화면(종료 직후)과 앱 시작 마무리가 부른다.
 *
 * 1. "워치만" 기록이면 013 수신 완료를 확인한다. 미완료면 report를 쓰지 않고 6으로 건너뛴다.
 * 2. 경로를 10m 간격으로 뽑아 DEM을 한 번 조회한다(1.5초, 재시도 없음).
 * 3. [FinalGapResolver] 결과를 `supplementTracking(Gap)`으로 한 번 쓴다. 확정 `gapSplits`의 유일한 writer다.
 * 4. 008 [FatigueFinalizer.finish]를 한 번 부른다.
 * 5. 판정 엔진의 확장 `evaluate`(DEM·`FinalGap` 자리가 있는 쪽)로 계산하고, report 영역과 보조값을 [FinalReportWriter]로 한 트랜잭션에 쓴다.
 * 6. 004 판정을 요청한다.
 *
 * report가 이미 있으면 아무것도 하지 않고 DEM도 다시 조회하지 않는다.
 * 앞선 처리가 GAP 묶음만 쓰고 멈췄다면 GAP은 다시 쓰지 않고(001은 묶음당 한 번만 받는다) DEM도 다시 조회하지 않는다.
 * 저장된 `gapSplits`와 [StoredGapSource]의 출처로 [FinalGapResolver.restore]한 값으로 판정해 저장 값과 판정 값이 같은 고도 기준을 쓰게 한다.
 */
class FinalizeRunResultUseCase
    @Inject
    constructor(
        private val runs: RunRepository,
        private val watchReceipt: WatchReceiptStatus,
        private val elevation: ElevationRepository,
        private val fatigueFinalizer: FatigueFinalizer,
        private val engine: ReportJudgementEngine,
        private val writer: FinalReportWriter,
        private val stageJudgement: StageJudgementRequest,
        private val storedGap: StoredGapSource,
        private val rules: ReportRuleSet,
        private val levelGuides: ResultLevelGuideSource = ResultLevelGuideSource.None,
    ) {
        suspend operator fun invoke(runId: RunId): FinalizeOutcome {
            val run = runs.observe(runId).first() ?: return failed(ValidationCodes.REQUIRED, "runId")
            if (run.inProgress) return failed(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
            if (run.report != null) return FinalizeOutcome.AlreadyFinalized

            // 1. 013 수신 확인
            if (run.mode == RunMode.WATCH && !watchReceipt.isReceiveComplete(runId)) {
                stageJudgement.request(runId)
                return FinalizeOutcome.AwaitingWatchData
            }

            // 2·3. DEM 조회와 확정 gapSplits 쓰기. 이미 썼으면 저장된 값으로 복원하고 DEM은 조회하지 않는다.
            val profile: ElevationProfile?
            val finalGap: FinalGap
            if (TrackingSupplementGroup.GAP in run.supplementedGroups) {
                val source =
                    when (val stored = storedGap.read(runId)) {
                        is DomainResult.Failure -> return FinalizeOutcome.Failed(stored.error)
                        is DomainResult.Success -> stored.value
                    }
                profile = null
                finalGap = FinalGapResolver.restore(run, source)
            } else {
                profile = lookupElevation(run)
                finalGap = FinalGapResolver.resolve(run, profile)
                val written = runs.supplementTracking(runId, TrackingSupplement.Gap(finalGap.gapSplits, finalGap.gapSource))
                if (written is DomainResult.Failure) return FinalizeOutcome.Failed(written.error)
            }

            // 4. 008 마감. 실패해도 판정은 저장된 값으로 이어 간다.
            val fatigue = fatigueFinalizer.finish(runId).getOrNull()

            // 5. 판정과 저장. 008이 쓴 신호까지 반영된 기록을 다시 읽는다.
            val latest = runs.observe(runId).first() ?: return failed(ValidationCodes.REQUIRED, "runId")
            val result =
                engine.evaluate(
                    run = latest,
                    fatigue = fatigue ?: latest.tracking.fatigueEvaluation,
                    elevation = profile,
                    finalGap = finalGap,
                    rules = ReportRules.from(rules),
                )
            val saved = writer.write(runId, ReportRecordMapper.toPortResult(result), ReportRecordMapper.toDetail(result))
            if (saved is DomainResult.Failure) return FinalizeOutcome.Failed(saved.error)

            // 6. 004 판정
            stageJudgement.request(runId)
            // 7. 승급이 반영된 새 현재 단계로 004 수준 안내를 받아 report에 보충한다.
            val judged = runs.observe(runId).first() ?: return FinalizeOutcome.Finalized(result)
            if (judged.judgement.status == com.learnrun.core.domain.model.run.JudgementStatus.PENDING) return FinalizeOutcome.Finalized(result)
            val reportRules = ReportRules.from(rules)
            val guide = levelGuides.evaluate(judged, judged.paceCriteriaMet(reportRules)) ?: return FinalizeOutcome.Finalized(result)
            val recommendation = com.learnrun.core.domain.report.coaching.RecommendationPolicy.recommend(
                com.learnrun.core.domain.report.coaching.RecommendationInput(
                    judged.kind, result.inRangeTimeRatio,
                    com.learnrun.core.domain.report.coaching.RecommendationPolicy.hasFatigueOrOverload(judged.tracking.fatigueSignals),
                    judged.report?.perceivedExertion, judged.checkIn?.fatigue, guide,
                ), reportRules,
            )
            val basis = guide.basis?.let { basis ->
                val kind = when {
                    judged.start.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.EXTEND -> LevelBasisKind.FIXED_TIME_DISTANCE
                    judged.start.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.REDUCE || judged.start.axis == com.learnrun.core.domain.model.Axis.RECORD -> LevelBasisKind.TARGET_DISTANCE_TIME
                    judged.start.axis == com.learnrun.core.domain.model.Axis.DURATION -> LevelBasisKind.CONTINUOUS_TIME
                    else -> LevelBasisKind.CONTINUOUS_DISTANCE
                }
                (basis.distanceMeters ?: basis.durationMs?.toDouble())?.let { LevelBasis(kind, it) }
            }
            val updated = judged.report?.copy(recommendation = recommendation) ?: return FinalizeOutcome.Finalized(result)
            val supplemented = writer.write(runId, com.learnrun.core.domain.port.ReportResult(updated), ReportRecordMapper.toDetail(result).copy(levelBasis = basis))
            if (supplemented is DomainResult.Failure) return FinalizeOutcome.Failed(supplemented.error)
            return FinalizeOutcome.Finalized(result.copy(recommendation = recommendation))
        }

        // 표본이 없거나 조회 실패·시간 초과면 null이다. 값이 모두 null인 응답은 저장소가 Unavailable로 돌려준다.
        private suspend fun lookupElevation(run: RunRecord): ElevationProfile? {
            val tracking = run.tracking
            val samples =
                ElevationSampler.sample(
                    route = tracking.routePoints,
                    pauses = tracking.pauses,
                    segments = tracking.segments,
                    spacingMeters = rules.demSampleSpacingMeters.toDouble(),
                    maxPoints = rules.demMaxPoints,
                )
            if (samples.isEmpty()) return null
            return withTimeoutOrNull(rules.demTimeoutMs) { elevation.lookup(samples) }?.getOrNull()
        }

        private fun failed(
            code: String,
            field: String,
        ): FinalizeOutcome = FinalizeOutcome.Failed(DomainError.Validation(code, field))
    }
