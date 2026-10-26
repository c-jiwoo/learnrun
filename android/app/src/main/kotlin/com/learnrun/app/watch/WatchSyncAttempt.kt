package com.learnrun.app.watch

import com.learnrun.core.data.watch.BackfillOutcome
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.CancellationException
import java.util.logging.Logger

/**
 * 종료 10분 뒤 worker의 한 번 시도(013 US3-4, T026). WorkManager 없이 분기를 검증할 수 있게 [WatchSyncWorker]에서 떼어 둔다.
 *
 * - Health Connect 백그라운드 읽기 권한이 없으면 읽지 않고 끝낸다. 다음 앱 실행 때 다시 본다.
 * - 조회·저장 실패([BackfillOutcome.FAILED])나 예외는 [maxAttempts]번째 시도 전까지 다시 시도한다.
 * - 권한 없음·채울 것 없음은 다시 시도하지 않는다.
 */
class WatchSyncAttempt(
    private val backgroundGranted: suspend () -> Boolean,
    private val backfill: suspend (RunId) -> BackfillOutcome,
    private val maxAttempts: Int = MAX_ATTEMPTS,
) {
    enum class Decision {
        DONE,
        RETRY,
    }

    /** [attempt]는 0부터 센다(WorkManager `runAttemptCount`). */
    suspend fun run(
        runId: RunId,
        attempt: Int,
    ): Decision {
        val outcome =
            try {
                if (!backgroundGranted()) return Decision.DONE
                backfill(runId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("워치 심박 보충 worker 실패: ${e.javaClass.simpleName}")
                BackfillOutcome.FAILED
            }
        return if (outcome == BackfillOutcome.FAILED && attempt + 1 < maxAttempts) Decision.RETRY else Decision.DONE
    }

    companion object {
        private val logger = Logger.getLogger(WatchSyncAttempt::class.java.name)

        /** 첫 시도를 포함한 최대 시도 횟수(초안 값). */
        const val MAX_ATTEMPTS = 3
    }
}
