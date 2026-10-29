package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.watch.WatchBatteryPolicy
import com.learnrun.core.domain.watch.WatchCapabilities
import com.learnrun.core.domain.watch.WatchConnection
import com.learnrun.core.domain.watch.WatchConnectionState
import com.learnrun.core.domain.watch.WatchSetupIssue
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.domain.watch.WatchStatusProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import java.time.Duration

/** phone Health Connect 읽기 권한. Health Connect가 없으면 둘 다 DENIED로 넘긴다. */
data class HealthConnectGrants(
    val heartRate: GrantState,
    val weight: GrantState,
) {
    companion object {
        val NONE = HealthConnectGrants(GrantState.DENIED, GrantState.DENIED)
    }
}

/**
 * Data Layer에서 본 워치로 현재 상태를 만드는 phone adapter(013 contracts/watch-prerun.md 1절).
 * 005와 설정 화면이 같은 인스턴스를 구독해야 하므로 app이 싱글턴으로 둔다.
 *
 * - 워치 목록은 지금 연결된 node와 워치 앱이 남긴 상태 DataItem을 합친다. 꺼진 워치도 DataItem이 남아 있어 끊김으로 보인다.
 * - 앱 설치는 capability로, 측정 권한·모델·SDK는 워치 앱이 올린 DataItem으로 판단한다.
 * - 통신되고 앱이 있는 node는 [WatchLinkStore]에 연결 시각을 남겨 여러 워치 중 마지막 것을 고른다.
 * - Data Layer 변경 알림이 오지 않는 node 연결·해제를 놓치지 않도록, 화면이 [observeState]·[observe]로 구독하는 동안만
 *   [pollInterval]마다 다시 읽는다. 화면 밖에서 쓰는 [observeQuietly]는 변경 알림과 [refresh]로만 읽는다.
 * - Wearable API를 쓸 수 없으면(phone에 Wear OS 앱 없음) 워치 없음으로 본다.
 */
class PhoneWatchConnection(
    private val client: WatchDataLayerClient,
    private val links: WatchLinkStore,
    healthConnect: Flow<HealthConnectGrants>,
    private val clock: Clock,
    scope: CoroutineScope,
    private val pollInterval: Duration = Duration.ofSeconds(30),
) : WatchStatusProvider {
    private val refreshes = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    // 폴링을 켜는 구독 수. 0이면 ticks를 멈춘다.
    private val pollers = MutableStateFlow(0)

    private val watches: Flow<Snapshot> =
        merge(refreshes, client.changes().catch { }, ticks())
            .onStart { emit(Unit) }
            .map { read() }
            .distinctUntilChanged()

    private val state: StateFlow<WatchConnectionState> =
        combine(watches, links.observe(), healthConnect.onStart { emit(HealthConnectGrants.NONE) }) { snapshot, link, grants ->
            WatchConnection.resolve(snapshot.capabilities(link, grants), snapshot.reachable, link.linked)
        }.distinctUntilChanged()
            .stateIn(scope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), INITIAL)

    /** 설정 화면용. 상태와 이유, 고른 워치를 함께 준다. 구독하는 동안 폴링한다. */
    fun observeState(): Flow<WatchConnectionState> = state.polling()

    /** 지금 상태. 설치·권한 화면을 열 대상 워치를 고를 때 쓴다. */
    val currentState: WatchConnectionState get() = state.value

    /** 005 시작 화면용. 구독하는 동안 폴링한다. */
    override fun observe(): Flow<WatchStatus> = state.polling().map { it.status }.distinctUntilChanged()

    override fun observeBatteryPercent(): Flow<Int?> =
        state
            .polling()
            .map { state ->
                state.watch?.batteryPercent?.takeIf { state.status == WatchStatus.CONNECTED }
            }.distinctUntilChanged()

    /** 화면 밖에서 지켜볼 때 쓴다. 폴링하지 않고 Data Layer 변경 알림과 [refresh]로만 바뀐다. */
    fun observeQuietly(): Flow<WatchStatus> = state.map { it.status }.distinctUntilChanged()

    /** 앱 복귀·설정 복귀처럼 워치 앱 상태가 바뀌었을 만한 때 다시 읽는다. */
    fun refresh() {
        refreshes.tryEmit(Unit)
    }

    private fun <T> Flow<T>.polling(): Flow<T> = onStart { pollers.update { it + 1 } }.onCompletion { pollers.update { it - 1 } }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun ticks(): Flow<Unit> =
        pollers
            .map { it > 0 }
            .distinctUntilChanged()
            .flatMapLatest { active ->
                if (!active) {
                    emptyFlow()
                } else {
                    flow {
                        while (true) {
                            delay(pollInterval.toMillis())
                            emit(Unit)
                        }
                    }
                }
            }

    private suspend fun read(): Snapshot {
        val snapshot =
            try {
                Snapshot(client.connectedNodes(), client.appNodeIds(), client.reports())
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Snapshot.EMPTY
            }
        val now = clock.now()
        snapshot.nodes
            .filter { it.nodeId in snapshot.appNodeIds }
            .forEach { links.markConnected(it.nodeId, now) }
        return snapshot
    }

    private data class Snapshot(
        val nodes: List<WatchNode>,
        val appNodeIds: Set<String>,
        val reports: List<WatchDeviceReport>,
    ) {
        val reachable: Set<String> get() = nodes.map { it.nodeId }.toSet()

        fun capabilities(
            links: WatchLinkStore.Links,
            grants: HealthConnectGrants,
        ): List<WatchCapabilities> {
            val reportsById = reports.associateBy { it.nodeId }
            val namesById = nodes.associate { it.nodeId to it.displayName }
            return (namesById.keys + reportsById.keys).sorted().map { nodeId ->
                val report = reportsById[nodeId]
                WatchCapabilities(
                    nodeId = nodeId,
                    model = report?.model?.takeIf { it.isNotBlank() } ?: namesById[nodeId].orEmpty(),
                    supported = WatchConnection.isSupported(report?.wearSdkInt),
                    appInstalled = nodeId in appNodeIds,
                    exercisePermission = report?.exercisePermission ?: GrantState.DENIED,
                    healthConnectHeartRate = grants.heartRate,
                    healthConnectWeight = grants.weight,
                    lastConnectedAt = links.lastConnectedAt[nodeId],
                    batteryPercent = WatchBatteryPolicy.validPercent(report?.batteryPercent),
                )
            }
        }

        companion object {
            val EMPTY = Snapshot(emptyList(), emptySet(), emptyList())
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MILLIS = 5_000L
        val INITIAL = WatchConnectionState(WatchSetupIssue.NO_WATCH.status, WatchSetupIssue.NO_WATCH, null)
    }
}
