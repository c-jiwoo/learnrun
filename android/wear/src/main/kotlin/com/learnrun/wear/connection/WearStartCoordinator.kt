package com.learnrun.wear.connection

import com.learnrun.core.domain.watch.WatchMeasurementStarter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeoutException
import java.util.logging.Logger

/** PHONE_WATCH 시작 실패 위치. GPS 수신 실패나 심박 신선도 판정과는 별개다. */
enum class WearStartFailure {
    PERMISSION,
    PREPARATION,
    CALLBACK_REGISTRATION,
    SENSOR_START,
    FOREGROUND_SERVICE,
}

class WearStartException(
    val stage: WearStartFailure,
    cause: Throwable,
) : Exception("워치 시작 실패: $stage", cause)

/**
 * 준비 → 서비스 승격 확인 → 센서 시작을 모두 마쳐야 시작 성공이다.
 * 준비를 선점한 뒤 실패·취소하면 자원을 정리한다. 준비가 거절되면 다른 WATCH 측정을 건드리지 않는다.
 * [prepare]는 자원 선점 직후 전달받은 콜백을 호출해야 하며, 이후 준비 단계가 실패해도 정리 대상이다.
 */
internal class WearStartCoordinator(
    private val prepare: suspend (onAcquired: () -> Unit) -> Unit,
    private val startForeground: suspend () -> Unit,
    private val startSensors: suspend () -> Unit,
    private val cleanup: suspend () -> Unit,
    private val onFailure: (WearStartFailure) -> Unit,
) {
    suspend fun start() {
        var stage = WearStartFailure.PREPARATION
        var prepared = false
        try {
            val completed =
                withTimeoutOrNull(WatchMeasurementStarter.START_TIMEOUT.toMillis()) {
                    // 준비 전체의 성공보다 선점 시점에 정리 책임을 넘겨받는다.
                    prepare { prepared = true }
                    stage = WearStartFailure.FOREGROUND_SERVICE
                    startForeground()
                    stage = WearStartFailure.SENSOR_START
                    startSensors()
                    true
                }
            if (completed != true) throw WearStartException(stage, TimeoutException("워치 시작 확인 시간 초과"))
        } catch (error: Exception) {
            if (prepared) {
                withContext(NonCancellable) {
                    try {
                        cleanup()
                    } catch (cleanupError: Exception) {
                        logger.warning("워치 시작 실패 후 정리 실패: ${cleanupError.javaClass.simpleName}")
                    }
                }
            }
            if (error is CancellationException) throw error
            val failure = (error as? WearStartException)?.stage ?: if (error is SecurityException) WearStartFailure.PERMISSION else stage
            onFailure(failure)
            logger.warning("워치 시작 실패 stage=$failure cause=${error.cause?.javaClass?.simpleName ?: error.javaClass.simpleName}")
            throw error
        }
    }

    private companion object {
        val logger: Logger = Logger.getLogger(WearStartCoordinator::class.java.name)
    }
}
