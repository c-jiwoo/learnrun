package com.learnrun.core.data.watch

import android.content.Context
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.AccountDeletionAck
import com.learnrun.core.domain.watch.WatchMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * phone의 PHONE_WATCH 메시지 송수신(013 T017). Data Layer MessageClient로 [WatchDataLayerPaths.MESSAGE_PATH]를 쓴다.
 *
 * - 보낼 대상은 [targetNodeId]가 고른 활성 워치다. 없거나 보내지 못하면 Offline이다.
 * - 받은 메시지는 [WatchMessageCodec]으로 풀고, 모르는 종류·깨진 본문은 버린다. 활성 워치가 정해져 있으면 그 노드가 보낸 것만 받고,
 *   아직 정해지지 않았으면 거르지 않는다. 활성 워치는 메시지마다 다시 읽으므로 긴 구독 중에 워치가 바뀌어도 따라간다.
 * - 계정 삭제 ACK([AccountDeletionAck])는 활성 워치가 아닌 노드가 보내도 받는다. 삭제 요청은 tombstone의 대상 노드로 [sendTo]로 보내므로
 *   그 워치가 지금 활성이 아닐 수 있다(T047).
 * - 수신은 앱 프로세스가 살아 있는 동안만 받는다. PHONE_WATCH 달리기 중에는 006 foreground service가 프로세스를 지킨다.
 */
class GmsWatchMessageChannel internal constructor(
    private val client: MessageClient,
    private val targetNodeId: () -> String?,
) : WatchMessageOutbox,
    WatchNodeOutbox,
    WatchMessageInbox {
    constructor(context: Context, targetNodeId: () -> String?) :
        this(Wearable.getMessageClient(context.applicationContext), targetNodeId)

    override suspend fun send(message: WatchMessage): DomainResult<Unit> {
        val nodeId = targetNodeId() ?: return DomainResult.Failure(DomainError.Offline)
        return sendTo(nodeId, message)
    }

    override suspend fun sendTo(
        nodeId: String,
        message: WatchMessage,
    ): DomainResult<Unit> {
        val bytes = WatchMessageCodec.encode(message) ?: return DomainResult.Failure(DomainError.Offline)
        return try {
            suspendCancellableCoroutine { continuation ->
                client
                    .sendMessage(nodeId, WatchDataLayerPaths.MESSAGE_PATH, bytes)
                    .addOnSuccessListener { continuation.resume(DomainResult.Success(Unit)) }
                    .addOnFailureListener { continuation.resume(DomainResult.Failure(DomainError.Offline)) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            DomainResult.Failure(DomainError.Offline)
        }
    }

    override fun messages(): Flow<WatchMessage> = messages {}

    override fun messages(onRegistered: () -> Unit): Flow<WatchMessage> =
        callbackFlow {
            val listener =
                MessageClient.OnMessageReceivedListener { event ->
                    if (event.path != WatchDataLayerPaths.MESSAGE_PATH) return@OnMessageReceivedListener
                    val message = WatchMessageCodec.decode(event.data) ?: return@OnMessageReceivedListener
                    if (message is AccountDeletionAck || isFromActiveWatch(event.sourceNodeId)) trySend(message)
                }
            client
                .addListener(listener)
                .addOnSuccessListener {
                    if (isActive) onRegistered() else client.removeListener(listener)
                }.addOnFailureListener { close(it) }
            awaitClose { client.removeListener(listener) }
        }

    private fun isFromActiveWatch(sourceNodeId: String): Boolean {
        val active = targetNodeId() ?: return true
        return sourceNodeId == active
    }
}
