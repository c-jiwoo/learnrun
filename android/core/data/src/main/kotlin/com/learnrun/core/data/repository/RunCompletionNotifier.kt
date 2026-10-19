package com.learnrun.core.data.repository

import com.learnrun.core.domain.port.RunCompleted
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 앱 프로세스 안의 run 완료 이벤트 통로(data-model 16절 1.1.0). 커밋이 끝난 뒤에만 [publish]한다.
 * replay가 없어 구독 전 이벤트는 받지 못한다. 구독자가 없거나 느려도 저장 쪽을 막지 않게 버퍼를 둔다.
 */
@Singleton
class RunCompletionNotifier
    @Inject
    constructor() {
        private val flow = MutableSharedFlow<RunCompleted>(extraBufferCapacity = BUFFER)

        val events: SharedFlow<RunCompleted> = flow.asSharedFlow()

        suspend fun publish(event: RunCompleted) {
            flow.emit(event)
        }

        private companion object {
            const val BUFFER = 64
        }
    }
