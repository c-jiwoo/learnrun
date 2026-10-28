package com.learnrun.core.data.watch

import android.content.Context
import android.net.Uri
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.learnrun.core.domain.model.GrantState
import com.learnrun.core.domain.watch.WatchBatteryPolicy
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** phone·watch가 같이 쓰는 Data Layer 이름. 바꾸면 이미 설치된 워치 앱과 서로 못 읽으므로 [com.learnrun.core.domain.watch.WatchProtocol] 버전 규칙을 따른다. */
object WatchDataLayerPaths {
    // wear/src/main/res/values/wear.xml의 android_wear_capabilities와 같아야 한다.
    const val APP_CAPABILITY = "learnrun_watch_app"

    // 워치 앱이 자기 모델·SDK·측정 권한을 올리는 DataItem.
    const val STATUS_PATH = "/learnrun/watch/status"
    const val KEY_MODEL = "model"
    const val KEY_SDK_INT = "sdkInt"
    const val KEY_EXERCISE_PERMISSION = "exercisePermission"
    const val KEY_UPDATED_AT = "updatedAt"
    const val KEY_BATTERY_PERCENT = "batteryPercent"

    // PHONE_WATCH 명령·ACK·시각 보정·실시간 packet. 본문은 WatchMessageCodec 형식이다.
    const val MESSAGE_PATH = "/learnrun/watch/message"
}

/** phone과 지금 연결된 Wear OS node. */
data class WatchNode(
    val nodeId: String,
    val displayName: String,
)

/** 워치 앱이 [WatchDataLayerPaths.STATUS_PATH]에 올린 상태. 워치가 꺼져 있어도 phone에 마지막 값이 남는다. */
data class WatchDeviceReport(
    val nodeId: String,
    val model: String,
    val wearSdkInt: Int,
    val exercisePermission: GrantState,
    val batteryPercent: Int? = null,
)

/** phone 쪽 Data Layer 읽기. 실제 구현은 [GmsWatchDataLayerClient]이고 테스트는 대역을 쓴다. */
interface WatchDataLayerClient {
    /** 지금 통신할 수 있는 node. */
    suspend fun connectedNodes(): List<WatchNode>

    /** 런런 워치 앱이 설치된 node. 지금 통신할 수 없는 node도 포함한다. */
    suspend fun appNodeIds(): Set<String>

    suspend fun reports(): List<WatchDeviceReport>

    /** 앱 설치·연결·상태 DataItem이 바뀌면 알린다. 무엇이 바뀌었는지는 위 함수로 다시 읽는다. */
    fun changes(): Flow<Unit>
}

/** Wearable API 구현. phone에 Wear OS 앱이 없으면 각 호출이 예외를 던지고, 호출하는 쪽이 워치 없음으로 본다. */
class GmsWatchDataLayerClient(
    context: Context,
) : WatchDataLayerClient {
    private val nodeClient = Wearable.getNodeClient(context)
    private val capabilityClient = Wearable.getCapabilityClient(context)
    private val dataClient = Wearable.getDataClient(context)

    override suspend fun connectedNodes(): List<WatchNode> = nodeClient.connectedNodes.await().map { WatchNode(it.id, it.displayName) }

    override suspend fun appNodeIds(): Set<String> =
        capabilityClient
            .getCapability(WatchDataLayerPaths.APP_CAPABILITY, CapabilityClient.FILTER_ALL)
            .await()
            .nodes
            .map { it.id }
            .toSet()

    override suspend fun reports(): List<WatchDeviceReport> {
        val uri =
            Uri
                .Builder()
                .scheme("wear")
                .path(WatchDataLayerPaths.STATUS_PATH)
                .build()
        val buffer = dataClient.getDataItems(uri, DataClient.FILTER_LITERAL).await()
        return try {
            buffer.mapNotNull { item ->
                val map = DataMapItem.fromDataItem(item).dataMap
                val nodeId = item.uri.host ?: return@mapNotNull null
                WatchDeviceReport(
                    nodeId = nodeId,
                    model = map.getString(WatchDataLayerPaths.KEY_MODEL).orEmpty(),
                    wearSdkInt = map.getInt(WatchDataLayerPaths.KEY_SDK_INT),
                    batteryPercent =
                        WatchBatteryPolicy.validPercent(
                            if (map.containsKey(
                                    WatchDataLayerPaths.KEY_BATTERY_PERCENT,
                                )
                            ) {
                                map.getInt(WatchDataLayerPaths.KEY_BATTERY_PERCENT)
                            } else {
                                null
                            },
                        ),
                    exercisePermission =
                        if (map.getBoolean(WatchDataLayerPaths.KEY_EXERCISE_PERMISSION)) GrantState.GRANTED else GrantState.DENIED,
                )
            }
        } finally {
            buffer.release()
        }
    }

    override fun changes(): Flow<Unit> =
        callbackFlow {
            val capabilityListener = CapabilityClient.OnCapabilityChangedListener { trySend(Unit) }
            val dataListener = DataClient.OnDataChangedListener { trySend(Unit) }
            capabilityClient.addListener(capabilityListener, WatchDataLayerPaths.APP_CAPABILITY)
            dataClient.addListener(dataListener)
            awaitClose {
                capabilityClient.removeListener(capabilityListener)
                dataClient.removeListener(dataListener)
            }
        }
}

// kotlinx-coroutines-play-services 없이 Task 결과를 기다린다.
private suspend fun <T> Task<T>.await(): T =
    suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { continuation.resume(it) }
        addOnFailureListener { continuation.resumeWithException(it) }
        addOnCanceledListener { continuation.cancel() }
    }
