package com.learnrun.core.data.fatigue

import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 빠른 재계산을 위한 힌트다. 버퍼가 차도 저장자를 막지 않고, 누락은 008의 DB 재확인으로 복구한다.
 * 008 `HeartRateBackfillListener`와 007 구간 심박 재계산이 같은 알림을 각각 받는다. 구독 전에 난 알림은 받지 않는다.
 */
@Singleton
class HeartRateBackfillNotificationsImpl
    @Inject
    constructor() : HeartRateBackfillNotifications {
        private val shared = MutableSharedFlow<RunId>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        override val events = shared.asSharedFlow()

        override suspend fun notifyStored(runId: RunId) {
            shared.tryEmit(runId)
        }
    }
