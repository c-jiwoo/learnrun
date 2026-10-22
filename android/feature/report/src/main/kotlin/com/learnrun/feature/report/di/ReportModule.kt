package com.learnrun.feature.report.di

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.feature.report.usecase.ComparisonPhrase
import com.learnrun.feature.report.usecase.CumulativeDistanceCard
import com.learnrun.feature.report.usecase.DistanceMilestoneRepository
import com.learnrun.feature.report.usecase.MilestoneForRun
import com.learnrun.feature.report.usecase.RunResultFinalizer
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * 009 결과 리포트 의존성. 판정 기준 세트와 종료 처리(`FinalizeRunResultUseCase`)가 쓰는 판정 엔진·다른 spec port를 내준다.
 * 고도 조회·report 저장(`FinalReportWriter`)은 core:data가 바인딩한다.
 */
@Module
@InstallIn(SingletonComponent::class)
object ReportModule {
    /** shared/rules/report-rules.json 값 그대로인 기준 세트. 값을 바꿀 때는 JSON과 version을 고친다. */
    @Provides
    fun reportRuleSet(): ReportRuleSet = ReportRuleSet.Default

    /** 규칙 값은 [ReportRuleSet] 하나에서 가져온다. */
    @Provides
    fun reportJudgementEngine(
        clock: Clock,
        rules: ReportRuleSet,
    ): ReportJudgementEngine = ReportJudgementEngine(clock, ReportRules.from(rules))

    // 아래는 다른 spec 코드가 dev에 들어오기 전까지의 기본 바인딩이다. 들어오면 그 구현으로 바꾼다.

    /** 013 전: "워치만" 기록은 전송이 끝난 뒤 저장되므로 수신 완료로 본다. */
    @Provides
    fun watchReceiptStatus(): WatchReceiptStatus = WatchReceiptStatus { true }

    /** 008 전: 마감하지 않는다. 종료 처리는 저장된 `tracking.fatigueEvaluation`으로 판정한다. */
    @Provides
    fun fatigueFinalizer(): FatigueFinalizer =
        object : FatigueFinalizer {
            override suspend fun finish(runId: RunId) = DomainResult.Failure(DomainError.Unavailable())
        }

    /** 004 `JudgementApplier`가 report 저장을 Room으로 감시해 판정을 확정하므로 따로 부를 것이 없다. */
    @Provides
    fun stageJudgementRequest(): StageJudgementRequest = StageJudgementRequest { }

    /** 앱 시작 때 core:data가 끊긴 종료 처리를 이 앱 범위 실행기로 마무리한다. */
    @Provides
    fun pendingReportFinalizer(finalizer: RunResultFinalizer): PendingReportFinalizer = finalizer

    /** 011 전: 이정표가 없어 축하하지 않고 카드 비교 문구도 없다. */
    @Provides
    fun distanceMilestoneRepository(): DistanceMilestoneRepository = NoDistanceMilestones
}

private object NoDistanceMilestones : DistanceMilestoneRepository {
    override fun observeForRun(runId: RunId): Flow<List<MilestoneForRun>> = flowOf(emptyList())

    override suspend fun markCelebrated(
        runId: RunId,
        targetKey: String,
    ): DomainResult<Unit> = DomainResult.Success(Unit)

    // 011 전: 누적 거리를 모르니 비교 문구가 없다. 카드 화면은 "비교 문구 넣기"를 숨긴다.
    override fun observeCumulative(): Flow<CumulativeDistanceCard> = flowOf(CumulativeDistanceCard(totalMeters = 0.0))

    override fun phrasesFor(
        totalMeters: Double,
        previousFirstKey: String?,
    ): List<ComparisonPhrase> = emptyList()
}
