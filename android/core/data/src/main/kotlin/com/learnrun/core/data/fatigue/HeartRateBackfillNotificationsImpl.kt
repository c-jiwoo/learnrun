package com.learnrun.core.data.fatigue

import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 빠른 재계산을 위한 힌트다. 버퍼가 차도 저장자를 막지 않고, 누락은 008의 DB 재확인으로 복구한다. */
@Singleton
class HeartRateBackfillNotificationsImpl
    @Inject
    constructor() : HeartRateBackfillNotifications {
        private val queue = Channel<RunId>(64, BufferOverflow.DROP_OLDEST)
        override val events = queue.receiveAsFlow()

        override suspend fun notifyStored(runId: RunId) {
            queue.trySend(runId)
        }
    }
