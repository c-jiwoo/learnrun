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
import com.learnrun.core.domain.report.FinalReportWriter
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportResult
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSampler
import com.learnrun.core.domain.report.gap.FinalGapResolver
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.feature.report.navigation.ReportEntry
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

    /** 011 기록 목록에서 다시 열었다. 종료 처리를 하지 않는다. */
    data object Reopened : FinalizeOutcome

    /** "워치만" 기록의 013 수신이 끝나지 않았다. report를 쓰지 않았고 004는 `PENDING`이다. */
    data object AwaitingWatchData : FinalizeOutcome

    data class Failed(
        val error: DomainError,
    ) : FinalizeOutcome
}

/**
 * 종료 처리 순서(contracts/result-values.md, gap-elevation.md). 종료 직후·결과 알림 진입에서 한 번 부른다.
 *
 * 1. "워치만" 기록이면 013 수신 완료를 확인한다. 미완료면 report를 쓰지 않고 6으로 건너뛴다.
 * 2. 경로를 10m 간격으로 뽑아 DEM을 한 번 조회한다(1.5초, 재시도 없음).
 * 3. [FinalGapResolver] 결과를 `supplementTracking(Gap)`으로 한 번 쓴다. 확정 `gapSplits`의 유일한 writer다.
 * 4. 008 [FatigueFinalizer.finish]를 한 번 부른다.
 * 5. 판정 엔진의 확장 `evaluate`(DEM·`FinalGap` 자리가 있는 쪽)로 계산하고, report 영역과 보조값을 [FinalReportWriter]로 한 트랜잭션에 쓴다.
 * 6. 004 판정을 요청한다.
 *
 * report가 이미 있거나 011에서 다시 연 결과는 아무것도 하지 않고 DEM도 다시 조회하지 않는다.
 * 앞선 처리가 GAP 묶음만 쓰고 멈췄다면 GAP은 다시 쓰지 않고(001은 묶음당 한 번만 받는다) 다음 단계로 이어 간다.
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
        private val rules: ReportRuleSet,
    ) {
        suspend operator fun invoke(
            runId: RunId,
            entry: ReportEntry,
        ): FinalizeOutcome {
            if (entry == ReportEntry.RECORDS) return FinalizeOutcome.Reopened
            val run = runs.observe(runId).first() ?: return failed(ValidationCodes.REQUIRED, "runId")
            if (run.inProgress) return failed(ValidationCodes.NOT_ALLOWED, "tracking.endedAt")
            if (run.report != null) return FinalizeOutcome.AlreadyFinalized

            // 1. 013 수신 확인
            if (run.mode == RunMode.WATCH && !watchReceipt.isReceiveComplete(runId)) {
                stageJudgement.request(runId)
                return FinalizeOutcome.AwaitingWatchData
            }

            // 2·3. DEM 조회와 확정 gapSplits 쓰기
            val profile = lookupElevation(run)
            val finalGap = FinalGapResolver.resolve(run, profile)
            if (TrackingSupplementGroup.GAP !in run.supplementedGroups) {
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
            return FinalizeOutcome.Finalized(result)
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
