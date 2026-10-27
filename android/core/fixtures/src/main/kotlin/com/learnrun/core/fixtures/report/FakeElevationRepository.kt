package com.learnrun.core.fixtures.report

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSample
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/**
 * 테스트용 DEM 조회. 고정 고도·기울기·`Unavailable`·지연을 고른다(quickstart: DEM은 이 fake로 바꾼다).
 * 받은 요청을 [requests]에 남겨 재열람에서 다시 조회하지 않는지 볼 수 있다.
 */
class FakeElevationRepository(
    var behavior: Behavior = Behavior.Fixed(50.0),
    private val fetchedAt: Instant = ReportGoldenSamples.CLOCK_INSTANT,
    private val dataset: String = DATASET,
) : ElevationRepository {
    sealed interface Behavior {
        /** 모든 점이 같은 고도. null이면 바다처럼 고도가 없다. */
        data class Fixed(
            val elevationMeters: Double?,
        ) : Behavior

        /** 누적 거리에 비례하는 고도 `baseMeters + distance × grade`. */
        data class Slope(
            val baseMeters: Double,
            val grade: Double,
        ) : Behavior

        /** 누적 거리별 고도를 직접 준다. */
        class ByDistance(
            val elevationAt: (Double) -> Double?,
        ) : Behavior

        /** 오프라인·timeout·5xx. */
        data object Unavailable : Behavior

        /** [delay]만큼 기다린 뒤 [then]으로 답한다. timeout 처리 확인용. */
        data class Delayed(
            val delay: Duration,
            val then: Behavior,
        ) : Behavior
    }

    private val received = mutableListOf<List<ElevationSample>>()

    val requests: List<List<ElevationSample>> get() = received.toList()

    override suspend fun lookup(samples: List<ElevationSample>): DomainResult<ElevationProfile> {
        received += samples
        return answer(behavior, samples)
    }

    private suspend fun answer(
        behavior: Behavior,
        samples: List<ElevationSample>,
    ): DomainResult<ElevationProfile> =
        when (behavior) {
            is Behavior.Fixed -> {
                profile(samples) { behavior.elevationMeters }
            }

            is Behavior.Slope -> {
                profile(samples) { behavior.baseMeters + it * behavior.grade }
            }

            is Behavior.ByDistance -> {
                profile(samples, behavior.elevationAt)
            }

            Behavior.Unavailable -> {
                DomainResult.Failure(DomainError.Unavailable())
            }

            is Behavior.Delayed -> {
                delay(behavior.delay.toMillis())
                answer(behavior.then, samples)
            }
        }

    private fun profile(
        samples: List<ElevationSample>,
        elevationAt: (Double) -> Double?,
    ): DomainResult<ElevationProfile> =
        DomainResult.Success(
            ElevationProfile(
                dataset = dataset,
                points = samples.map { ElevationPoint(it.distanceMeters, elevationAt(it.distanceMeters)) },
                fetchedAt = fetchedAt,
            ),
        )

    companion object {
        // research 6절 임시 데이터셋.
        const val DATASET = "copernicus-glo30"
    }
}
