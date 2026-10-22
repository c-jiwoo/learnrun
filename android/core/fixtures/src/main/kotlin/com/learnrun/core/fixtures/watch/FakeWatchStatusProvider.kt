package com.learnrun.core.fixtures.watch

import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.domain.watch.WatchStatusProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 005·설정 화면 테스트용 [WatchStatusProvider]. [emit]으로 상태를 바꾼다. 기본값은 워치 없음이다. */
class FakeWatchStatusProvider(
    initial: WatchStatus = WatchStatus.NOT_PAIRED,
) : WatchStatusProvider {
    private val state = MutableStateFlow(initial)

    val current: WatchStatus get() = state.value

    fun emit(status: WatchStatus) {
        state.value = status
    }

    override fun observe(): Flow<WatchStatus> = state.asStateFlow()
}
