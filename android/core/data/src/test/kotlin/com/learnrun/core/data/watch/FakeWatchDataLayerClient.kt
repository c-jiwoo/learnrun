package com.learnrun.core.data.watch

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow

/** phone Data Layer 읽기 대역. 값을 바꾼 뒤 [changed]를 부르면 변경 알림을 보낸다. */
internal class FakeWatchDataLayerClient : WatchDataLayerClient {
    var nodes: List<WatchNode> = emptyList()
    var appNodes: Set<String> = emptySet()
    var reports: List<WatchDeviceReport> = emptyList()
    var failure: Exception? = null
    private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)

    fun changed() {
        changes.tryEmit(Unit)
    }

    override suspend fun connectedNodes(): List<WatchNode> = failure?.let { throw it } ?: nodes

    override suspend fun appNodeIds(): Set<String> = failure?.let { throw it } ?: appNodes

    override suspend fun reports(): List<WatchDeviceReport> = failure?.let { throw it } ?: reports

    override fun changes(): Flow<Unit> = changes
}
