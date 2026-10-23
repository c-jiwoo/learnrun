package com.learnrun.wear.connection

import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.learnrun.core.data.watch.WatchDataLayerPaths
import com.learnrun.core.data.watch.WatchMessageCodec
import kotlinx.coroutines.launch

/**
 * phone이 보낸 PHONE_WATCH 메시지를 받아 [WearMessageRouter]에 넘긴다(013 T017).
 * 워치 앱이 꺼져 있어도 메시지가 오면 시스템이 이 서비스를 깨운다. 모르는 메시지는 버린다.
 */
class WearMessageListenerService : WearableListenerService() {
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != WatchDataLayerPaths.MESSAGE_PATH) return
        val message = WatchMessageCodec.decode(event.data) ?: return
        val runtime = WearWatchRuntime.get(this)
        runtime.scope.launch { runtime.router.onMessage(message) }
    }
}
