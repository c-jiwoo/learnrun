package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.WatchSampleMerge
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 워치 재전송과 Health Connect의 읽기·병합·저장을 직렬화한다. 외부 조회는 이 잠금 밖에서 한다.
 * 동기화 등 다른 쓰기와 경합하면 최신 기록으로 다시 병합하며, 그 밖의 실패는 호출자가 재시도하도록 돌려준다.
 */
@Singleton
class WatchHeartRateWriter
    @Inject
    constructor(
        private val runs: RunRepository,
    ) {
        private val mutex = Mutex()

        /** null 병합 결과는 아직 보충할 수 없는 기록이다. 성공 값은 새 표본을 저장했는지 나타낸다. */
        suspend fun write(
            runId: RunId,
            merge: (RunRecord) -> List<HeartRateSample>?,
        ): DomainResult<Boolean> =
            mutex.withLock {
                repeat(3) {
                    val run =
                        runs.observe(runId).first()
                            ?: return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "runId")
                    val merged =
                        merge(run)
                            ?: return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "heartRateSamples")
                    val existing = run.tracking.heartRateSamples.orEmpty()
                    // seq만 다시 매긴 결과는 새 표본이 아니다. 저장하면 보충 묶음과 008 알림이 헛돈다.
                    if (merged.size == existing.size && WatchSampleMerge.keepsAll(existing, merged)) {
                        return@withLock DomainResult.Success(false)
                    }
                    when (val result = runs.supplementTracking(runId, TrackingSupplement.HeartRate(merged))) {
                        is DomainResult.Success -> {
                            return@withLock DomainResult.Success(true)
                        }

                        is DomainResult.Failure -> {
                            val error = result.error
                            val raced =
                                error is DomainError.Conflict ||
                                    (
                                        error is DomainError.Validation && error.code == ValidationCodes.NOT_ALLOWED &&
                                            error.field == "heartRateSamples"
                                    )
                            if (!raced) return@withLock result
                        }
                    }
                }
                DomainResult.Failure(DomainError.Conflict("HR_SAMPLES_CHANGED"))
            }
    }
