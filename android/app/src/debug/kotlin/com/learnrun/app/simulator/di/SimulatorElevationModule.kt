package com.learnrun.app.simulator.di

import com.learnrun.core.data.elevation.ElevationLookupOverride
import com.learnrun.core.data.elevation.ElevationRepositoryImpl
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.simulator.inputs.SwitchingElevationRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/**
 * debug 빌드의 DEM 고도 조회(015 FR-038, T126). 시뮬레이터 가상 입력이 설치된 동안은 서버 DEM을 조회하지 않아
 * 시나리오 코스 고도로 경사 보정 페이스를 계산한다. 평소에는 [ElevationRepositoryImpl]을 그대로 쓴다. release에는 이 바인딩이 없다.
 */
@Module
@InstallIn(SingletonComponent::class)
object SimulatorElevationModule {
    @Provides
    @ElevationLookupOverride
    fun elevationRepository(real: ElevationRepositoryImpl): ElevationRepository = SwitchingElevationRepository(real)
}
