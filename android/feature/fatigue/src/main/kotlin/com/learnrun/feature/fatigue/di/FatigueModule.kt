package com.learnrun.feature.fatigue.di

import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.FatigueSignalSource
import com.learnrun.feature.fatigue.FatigueFinalizerImpl
import com.learnrun.feature.fatigue.FatigueScope
import com.learnrun.feature.fatigue.FatigueSignalFeed
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/**
 * 008 바인딩. `FatigueSession`·`FatigueContextLoader`는 생성자 주입이고, 판정 요약 저장소는 core:data가 바인딩한다.
 * 006 엔진이 구독하는 `@FatigueSignals` Flow는 006 qualifier라 app 모듈이 [FatigueSignalFeed.events]로 연결한다.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class FatigueModule {
    @Binds
    abstract fun signalSource(feed: FatigueSignalFeed): FatigueSignalSource

    @Binds
    abstract fun finalizer(impl: FatigueFinalizerImpl): FatigueFinalizer

    companion object {
        @Provides
        fun ruleSet(): FatigueRuleSet = FatigueRuleSet.DEFAULT

        @Provides
        @Singleton
        @FatigueScope
        fun sessionScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
