package com.learnrun.core.data.elevation

import com.learnrun.core.data.elevation.remote.ElevationApi
import com.learnrun.core.data.elevation.remote.ElevationLookupRequestDto
import com.learnrun.core.data.elevation.remote.ElevationLookupResponseDto
import com.learnrun.core.data.elevation.remote.LatLngDto
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.report.elevation.ElevationRepository
import com.learnrun.core.domain.report.elevation.ElevationSample
import com.learnrun.core.domain.report.elevation.ElevationSampler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import javax.inject.Inject

/**
 * 서버 DEM 조회(T040, contracts/gap-elevation.md). 표본은 `ElevationSampler`로 10m 간격·최대 4,000점으로 뽑아 넘긴다.
 *
 * - 4,000점을 넘으면 처음·끝을 남기고 고르게 솎아 보낸다(서버 400을 피한다). 빈 목록은 보내지 않고 Validation(REQUIRED)이다.
 * - timeout 1.5초, 재시도 없음. 오프라인·timeout·5xx(타일 미설정 503 `ELEVATION_UNAVAILABLE` 포함)·그 밖의 오류 응답은 모두 `Unavailable`이다.
 *   종료 처리는 어떤 실패든 006 기기 고도 GAP으로 넘어가므로 실패 종류를 나누지 않는다.
 * - 값이 모두 null이거나 길이가 요청과 다른 응답도 `Unavailable`이다.
 * - 요청 좌표를 로그에 남기지 않고 결과를 따로 저장하지 않는다. 저장은 `FinalizeRunResultUseCase`가 001 `Report.elevationProfile`로 한다.
 */
class ElevationRepositoryImpl
    @Inject
    constructor(
        private val api: ElevationApi,
        private val clock: Clock,
    ) : ElevationRepository {
        override suspend fun lookup(samples: List<ElevationSample>): DomainResult<ElevationProfile> {
            if (samples.isEmpty()) return validationFailure(ValidationCodes.REQUIRED, "samples")
            val sent = ElevationSampler.limit(samples, ElevationRepository.MAX_SAMPLES)
            val request = ElevationLookupRequestDto(sent.map { LatLngDto(it.latitude, it.longitude) })
            val response =
                try {
                    withTimeoutOrNull(ElevationRepository.TIMEOUT_MS) { apiCall { api.lookup(request) } }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SerializationException) {
                    // 계약과 다른 응답 본문.
                    null
                } as? DomainResult.Success<ElevationLookupResponseDto> ?: return UNAVAILABLE
            val elevations = response.value.elevationsMeters
            if (elevations.size != sent.size || elevations.all { it == null }) return UNAVAILABLE
            return DomainResult.Success(
                ElevationProfile(
                    dataset = response.value.dataset,
                    points = sent.zip(elevations) { sample, elevation -> ElevationPoint(sample.distanceMeters, elevation) },
                    fetchedAt = clock.now(),
                ),
            )
        }

        private companion object {
            val UNAVAILABLE = DomainResult.Failure(DomainError.Unavailable())
        }
    }
