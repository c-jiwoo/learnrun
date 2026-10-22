package com.learnrun.core.domain.report.elevation

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.ElevationProfile

/** DEM 조회 표본 한 점. [distanceMeters]는 경로 누적 거리이고 결과 `ElevationPoint.distanceMeters`에 그대로 들어간다. */
data class ElevationSample(
    val distanceMeters: Double,
    val latitude: Double,
    val longitude: Double,
)

/**
 * 서버 DEM 고도 조회 port(contracts/gap-elevation.md, `POST /elevation:lookup`). 구현은 `core/data/elevation`에 둔다.
 *
 * - 10m 간격 최대 [MAX_SAMPLES]점, timeout 1.5초, 재시도 없음. 오프라인·timeout·5xx는 `Unavailable`이다.
 * - 요청 좌표를 로그에 남기지 않는다.
 * - 결과는 따로 캐시하지 않는다. `FinalizeRunResultUseCase`가 001 1.1.0 `Report.elevationProfile`로 저장하고,
 *   report가 이미 있는 기록(재열람·다른 기기)은 저장된 값을 읽고 다시 조회하지 않는다.
 */
interface ElevationRepository {
    suspend fun lookup(samples: List<ElevationSample>): DomainResult<ElevationProfile>

    companion object {
        const val MAX_SAMPLES = ElevationProfile.MAX_POINTS
        const val SAMPLE_SPACING_METERS = 10.0
        const val TIMEOUT_MS = 1_500L
    }
}
