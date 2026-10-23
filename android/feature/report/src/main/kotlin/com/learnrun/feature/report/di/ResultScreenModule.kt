package com.learnrun.feature.report.di

import com.learnrun.core.domain.engagement.XpRepository
import com.learnrun.core.domain.engagement.XpRepositoryXpSource
import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.core.domain.report.slot.FatigueSectionSource
import com.learnrun.core.domain.report.slot.XpSource
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

/** 화면이 사라진 뒤에도 끝내야 하는 일(종료 처리, 답하지 않은 짧은 기록 hold 해제, 축하 처리)을 도는 앱 범위 scope. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ReportBackgroundScope

/**
 * 결과 화면(T044·T045) 의존성. 다른 스펙 자리 port의 기본값과 화면 밖 작업 scope를 내준다.
 * 008·010이 들어오면 자리 port를 그 구현으로 바꾼다. XP 자리는 012 구현을 쓴다. 종료 처리·축하 port는 ReportModule에 있다.
 */
@Module
@InstallIn(SingletonComponent::class)
object ResultScreenModule {
    // 008 FatigueSectionMapper 전까지 피로 자리를 비운다.
    @Provides
    fun fatigueSectionSource(): FatigueSectionSource = FatigueSectionSource.None

    // 010 FeedbackRepository 구현 전까지 AI 자리를 접는다.
    @Provides
    fun aiFeedbackSource(): AiFeedbackSource = AiFeedbackSource.Hidden

    // 012 XP 적립 기록을 읽는다. 적립이 없으면 null이라 XP 자리를 비운다(012 US1-4).
    @Provides
    fun xpSource(xp: XpRepository): XpSource = XpRepositoryXpSource(xp)

    @Provides
    @Singleton
    @ReportBackgroundScope
    fun reportBackgroundScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
}
