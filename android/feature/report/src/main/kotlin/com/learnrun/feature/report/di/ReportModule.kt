package com.learnrun.feature.report.di

import com.learnrun.core.domain.report.ReportRuleSet
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 009 결과 리포트 의존성. 지금은 판정 기준 세트만 내준다.
 * 종료 처리(`RunFinalizer`)·결과 ViewModel·고도 조회 연결은 US1부터 여기에 더한다.
 */
@Module
@InstallIn(SingletonComponent::class)
object ReportModule {
    /** shared/rules/report-rules.json 값 그대로인 기준 세트. 값을 바꿀 때는 JSON과 version을 고친다. */
    @Provides
    fun reportRuleSet(): ReportRuleSet = ReportRuleSet.Default
}
