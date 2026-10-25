package com.learnrun.core.data.watch

import android.content.Context
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.watch.WatchMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * phone의 PHONE_WATCH 메시지 송수신(013 T017). Data Layer MessageClient로 [WatchDataLayerPaths.MESSAGE_PATH]를 쓴다.
 *
 * - 보낼 대상은 [targetNodeId]가 고른 활성 워치다. 없거나 보내지 못하면 Offline이다.
 * - 받은 메시지는 [WatchMessageCodec]으로 풀고, 모르는 종류·깨진 본문은 버린다.
 * - 수신은 앱 프로세스가 살아 있는 동안만 받는다. PHONE_WATCH 달리기 중에는 006 foreground service가 프로세스를 지킨다.
 */
class GmsWatchMessageChannel(
    context: Context,
    private val targetNodeId: () -> String?,
) : WatchMessageOutbox,
    WatchMessageInbox {
    private val client = Wearable.getMessageClient(context.applicationContext)

    override suspend fun send(message: WatchMessage): DomainResult<Unit> {
        val nodeId = targetNodeId() ?: return DomainResult.Failure(DomainError.Offline)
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

    override fun messages(): Flow<WatchMessage> =
        callbackFlow {
            val nodeId = targetNodeId()
            val listener =
                MessageClient.OnMessageReceivedListener { event ->
                    if (event.path == WatchDataLayerPaths.MESSAGE_PATH && event.sourceNodeId == nodeId) {
                        WatchMessageCodec.decode(event.data)?.let { trySend(it) }
                    }
                }
            client.addListener(listener)
            awaitClose { client.removeListener(listener) }
        }
}
