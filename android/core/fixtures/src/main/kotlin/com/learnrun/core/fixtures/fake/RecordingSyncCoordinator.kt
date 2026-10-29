package com.learnrun.core.fixtures.fake

import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.util.concurrent.ConcurrentLinkedQueue

/** 네트워크·작업 예약 없이 sync 요청과 호출 시점만 확인하는 테스트 대역. */
class RecordingSyncCoordinator(
    private val onRequest: (SyncReason) -> Unit = {},
) : SyncCoordinator {
    private val requests = ConcurrentLinkedQueue<SyncReason>()
    val reasons: List<SyncReason> get() = requests.toList()

    override fun requestSync(reason: SyncReason) {
        requests.add(reason)
        onRequest(reason)
    }

    override fun observeStatus(): Flow<SyncStatus> = emptyFlow()
}
