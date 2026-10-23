package com.learnrun.core.data.fatigue

import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/** 구독 전 알림도 보관하고, 버퍼가 차면 송신을 기다려 runId를 조용히 버리지 않는다. */
@Singleton
class HeartRateBackfillNotificationsImpl
    @Inject
    constructor() : HeartRateBackfillNotifications {
        private val queue = Channel<RunId>(Channel.BUFFERED)
        override val events = queue.receiveAsFlow()

        override suspend fun notifyStored(runId: RunId) = queue.send(runId)
    }
