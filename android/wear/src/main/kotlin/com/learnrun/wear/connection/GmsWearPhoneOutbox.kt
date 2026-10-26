package com.learnrun.wear.connection

import android.content.Context
import com.google.android.gms.tasks.Task
import com.google.android.gms.wearable.Wearable
import com.learnrun.core.data.watch.WatchDataLayerPaths
import com.learnrun.core.data.watch.WatchMessageCodec
import com.learnrun.core.domain.watch.WatchMessage
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.logging.Logger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 워치가 phone에 PHONE_WATCH 메시지를 보낸다(013 T017). 가까이 연결된 node를 phone으로 본다.
 * 보내지 못하면 예외를 던지고, 받는 쪽([WearLiveSender], [WearMessageRouter])이 측정을 멈추지 않고 넘긴다.
 * 인코딩할 수 없는 메시지는 보낸 것으로 두고 로그만 남긴다. 예외로 던지면 그 packet이 run의 재전송 줄을 영영 막는다.
 */
class GmsWearPhoneOutbox(
    context: Context,
) : WearPhoneOutbox {
    private val appContext = context.applicationContext

    override suspend fun send(message: WatchMessage) {
        val bytes =
            WatchMessageCodec.encode(message)
                ?: return logger.warning("워치 메시지 인코딩 실패: ${message.javaClass.simpleName}")
        val nodes = Wearable.getNodeClient(appContext).connectedNodes.await()
        val phone = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull() ?: error("phone not connected")
        Wearable.getMessageClient(appContext).sendMessage(phone.id, WatchDataLayerPaths.MESSAGE_PATH, bytes).await()
    }

    private suspend fun <T> Task<T>.await(): T =
        suspendCancellableCoroutine { continuation ->
            addOnSuccessListener { continuation.resume(it) }
            addOnFailureListener { continuation.resumeWithException(it) }
            addOnCanceledListener { continuation.cancel() }
        }

    private companion object {
        val logger: Logger = Logger.getLogger(GmsWearPhoneOutbox::class.java.name)
    }
}
