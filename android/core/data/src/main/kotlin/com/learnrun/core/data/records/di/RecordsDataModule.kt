package com.learnrun.core.data.records.di

import com.learnrun.core.data.records.WeightRecordRepositoryImpl
import com.learnrun.core.domain.records.WeightRecordRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 기존 data 구조대로 fake·server 모두 Room 저장소를 쓴다. 네트워크 교체는 flavor API가 맡는다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class RecordsDataModule {
    @Binds
    @Singleton
    abstract fun weightRecordRepository(implementation: WeightRecordRepositoryImpl): WeightRecordRepository
}
