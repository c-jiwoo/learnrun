package com.learnrun.core.data.elevation

import com.learnrun.core.domain.report.elevation.ElevationRepository
import dagger.BindsOptionalOf
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Provider
import javax.inject.Qualifier
import javax.inject.Singleton

/**
 * 009 Macrobenchmark(`:benchmark`)용 DEM 조회 대체. app의 benchmark 빌드 타입 소스(`app/src/benchmark`)만 이 qualifier로
 * 지연 fake를 바인딩한다. debug·release에는 바인딩이 없어 [ElevationRepositoryImpl]을 그대로 쓴다.
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ElevationLookupOverride

/** 009 DEM 고도 조회 주입. [com.learnrun.core.data.elevation.remote.ElevationApi]는 flavor별 ElevationApiModule이 만든다. */
@Module
@InstallIn(SingletonComponent::class)
abstract class ElevationDataModule {
    @BindsOptionalOf
    @ElevationLookupOverride
    abstract fun elevationLookupOverride(): ElevationRepository

    companion object {
        @Provides
        @Singleton
        fun elevationRepository(
            impl: Provider<ElevationRepositoryImpl>,
            @ElevationLookupOverride override: Optional<ElevationRepository>,
        ): ElevationRepository = override.orElseGet { impl.get() }
    }
}
