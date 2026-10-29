package com.learnrun.feature.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.logging.Level
import java.util.logging.Logger

/**
 * 013 심박 보충 알림을 받아 그 기록의 구간 심박 비율을 다시 계산한다(FR-021, contracts/interval-result.md).
 * 알림은 유실될 수 있는 힌트라, 받은 기록만 다시 계산하고 기록 전체를 주기적으로 훑지 않는다.
 * 인터벌이 아니거나 바뀐 구간이 없는 기록은 [IntervalHeartRateRecalculator]가 쓰지 않고 넘어간다.
 */
class IntervalHeartRateBackfillListener(
    private val notifications: HeartRateBackfillNotifications,
    private val recalculator: IntervalHeartRateRecalculator,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null
    private val logger = Logger.getLogger("IntervalHeartRate")

    @Synchronized
    fun install() {
        if (job?.isActive == true) return
        job =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                notifications.events.collect { runId ->
                    val result =
                        try {
                            recalculator.recalculateWithRetry(runId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: RuntimeException) {
                            logger.log(Level.WARNING, "구간 심박 재계산 실패: $runId", e)
                            null
                        }
                    if (result is DomainResult.Failure) logger.warning("구간 심박 재계산 실패: $runId ${result.error}")
                }
            }
    }
}
