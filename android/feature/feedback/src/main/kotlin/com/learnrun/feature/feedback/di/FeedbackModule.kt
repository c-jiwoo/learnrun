package com.learnrun.feature.feedback.di

import com.learnrun.core.domain.report.slot.AiFeedbackSource
import com.learnrun.feature.feedback.FeedbackAiSource
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** 009 결과 화면 AI 자리에 010 구현을 끼운다(T036). 009 `ResultScreenModule`의 `AiFeedbackSource.Hidden` 기본값을 대신한다. */
@Module
@InstallIn(SingletonComponent::class)
interface FeedbackModule {
    @Binds
    fun aiFeedbackSource(source: FeedbackAiSource): AiFeedbackSource
}
