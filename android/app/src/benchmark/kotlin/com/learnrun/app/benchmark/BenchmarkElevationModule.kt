package com.learnrun.app.benchmark

import com.learnrun.core.data.elevation.ElevationLookupOverride
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.fixtures.report.FakeElevationRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Duration
import java.time.Instant

/**
 * benchmark 빌드에만 들어가는 DEM 조회 대체(009 T077·T078). 서버 대신 1.4초 뒤 완만한 오르막 고도를 돌려준다.
 * 1.4초는 DEM 조회 제한(1.5초) 안에서 가장 늦은 응답이라 결과 표시 3초(SC-001)의 나쁜 경우를 잰다.
 */
@Module
@InstallIn(SingletonComponent::class)
object BenchmarkElevationModule {
    private val DEM_DELAY: Duration = Duration.ofMillis(1_400)

    @Provides
    @ElevationLookupOverride
    fun delayedElevation(): ElevationRepository =
        FakeElevationRepository(
            behavior =
                FakeElevationRepository.Behavior.Delayed(
                    delay = DEM_DELAY,
                    then = FakeElevationRepository.Behavior.Slope(baseMeters = 30.0, grade = 0.01),
                ),
            fetchedAt = Instant.now(),
        )
}
