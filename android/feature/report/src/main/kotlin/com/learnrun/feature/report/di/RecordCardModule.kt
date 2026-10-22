package com.learnrun.feature.report.di

import com.learnrun.core.domain.report.card.CardImageSweeper
import com.learnrun.feature.report.card.CardImageStore
import com.learnrun.feature.report.card.FileCardImageStore
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * 기록 카드(US5) 이미지 파일 저장소와 앱 시작 정리(core:data `RecordCardImageStartup`이 부른다).
 * 카드 메타데이터 저장소(`RecordCardRepository`)는 core:data가 바인딩한다.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RecordCardModule {
    @Binds
    abstract fun cardImageStore(impl: FileCardImageStore): CardImageStore

    @Binds
    abstract fun cardImageSweeper(impl: FileCardImageStore): CardImageSweeper
}
