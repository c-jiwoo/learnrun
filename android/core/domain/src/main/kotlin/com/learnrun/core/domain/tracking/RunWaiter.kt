package com.learnrun.core.domain.tracking

import kotlinx.coroutines.CoroutineScope

/**
 * 엔진 runner·음성 큐가 기다리는 시간 port. 운영은 [REAL]로 코루틴 `delay`를 그대로 쓴다.
 * 015 시뮬레이터는 가상 시간을 따르는 구현을 넣어 배속·일시정지에서도 tick·대기 순서를 지킨다(015 research 3절).
 */
interface RunWaiter {
    suspend fun delay(ms: Long)

    suspend fun <T> withTimeoutOrNull(
        ms: Long,
        block: suspend CoroutineScope.() -> T,
    ): T?

    companion object {
        val REAL: RunWaiter =
            object : RunWaiter {
                override suspend fun delay(ms: Long) = kotlinx.coroutines.delay(ms)

                override suspend fun <T> withTimeoutOrNull(
                    ms: Long,
                    block: suspend CoroutineScope.() -> T,
                ): T? = kotlinx.coroutines.withTimeoutOrNull(ms, block)
            }
    }
}
