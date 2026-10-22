package com.learnrun.core.data.elevation

import com.learnrun.core.domain.report.elevation.ElevationRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** 009 DEM 고도 조회 주입. [com.learnrun.core.data.elevation.remote.ElevationApi]는 flavor별 ElevationApiModule이 만든다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ElevationDataModule {
    @Binds
    @Singleton
    abstract fun elevationRepository(impl: ElevationRepositoryImpl): ElevationRepository
}
