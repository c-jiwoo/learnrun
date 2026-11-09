package com.learnrun.feature.report.di

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.fatigue.report.FatigueSectionMapper
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.coaching.ImprovementHintProvider
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.feature.report.usecase.LevelGuidanceUpdater
import com.learnrun.feature.report.usecase.ReportLevelGuidanceUpdater
import com.learnrun.feature.report.usecase.RunResultFinalizer
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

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
    ): ReportJudgementEngine =
        ReportJudgementEngine(
            clock,
            ReportRules.from(rules),
            improvementHintProvider = ImprovementHintProvider(FatigueSectionMapper::improvementHint),
        )

    // 아래는 다른 spec 코드가 dev에 들어오기 전까지의 기본 바인딩이다. 들어오면 그 구현으로 바꾼다.

    /** 013 전: "워치만" 기록은 전송이 끝난 뒤 저장되므로 수신 완료로 본다. */
    @Provides
    fun watchReceiptStatus(): WatchReceiptStatus = WatchReceiptStatus { true }

    /** 004 판정·승급이 반영된 뒤 009가 결과 수준 안내를 만든다. Room 감시와 겹쳐도 판정은 한 번만 적용한다. */
    @Provides
    fun stageJudgementRequest(applier: com.learnrun.core.domain.report.ReportStageFinalizer): StageJudgementRequest =
        StageJudgementRequest { applier.finalizeRun(it) }

    /** 종료 처리와 결과 화면이 수준 안내·근거를 한 트랜잭션으로 보충한다. */
    @Provides
    fun levelGuidanceUpdater(impl: ReportLevelGuidanceUpdater): LevelGuidanceUpdater = impl

    /** 앱 시작 때 core:data가 끊긴 종료 처리를 이 앱 범위 실행기로 마무리한다. */
    @Provides
    fun pendingReportFinalizer(finalizer: RunResultFinalizer): PendingReportFinalizer = finalizer
}
