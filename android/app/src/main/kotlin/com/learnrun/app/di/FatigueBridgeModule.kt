package com.learnrun.app.di

import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.feature.fatigue.FatigueSignalFeed
import com.learnrun.feature.tracking.di.FatigueSignals
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.SharedFlow

/** 008 신호 Flow를 006 엔진이 구독하는 `@FatigueSignals` 자리에 꽂는다. feature 모듈끼리는 서로 참조하지 않아 app이 잇는다. */
@Module
@InstallIn(SingletonComponent::class)
object FatigueBridgeModule {
    @Provides
    @FatigueSignals
    fun fatigueSignals(feed: FatigueSignalFeed): SharedFlow<FatigueSignal> = feed.events
}
