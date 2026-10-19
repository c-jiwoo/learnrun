package com.learnrun.core.data.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncReason
import java.util.concurrent.ConcurrentHashMap

/**
 * 기본 네트워크가 인터넷 검증(VALIDATED)을 마치면 [SyncReason.CONNECTIVITY_RESTORED]로 한 번 보낸다(SC-006).
 * 이 이유일 때만 네트워크 오류 backoff를 건너뛰므로 연결 하나당 한 번만 부른다. capability 변경(신호 세기 등)은
 * 같은 연결이라 다시 부르지 않고, 끊겼다가 다시 검증되거나 다른 네트워크로 바뀌면 새로 부른다.
 * 프로세스가 살아 있을 때만 받는다. 프로세스가 없을 때는 [SyncBackoff.OFFLINE_MAX] 상한과 예약 작업이 맡는다.
 * app의 Application이 [install]한다.
 */
class ConnectivitySyncTrigger(
    private val context: Context,
    private val sync: SyncCoordinator,
) {
    private val validated = ConcurrentHashMap.newKeySet<Network>()

    internal val callback =
        object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(
                network: Network,
                networkCapabilities: NetworkCapabilities,
            ) {
                val usable =
                    networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                if (!usable) {
                    validated.remove(network)
                } else if (validated.add(network)) {
                    sync.requestSync(SyncReason.CONNECTIVITY_RESTORED)
                }
            }

            override fun onLost(network: Network) {
                validated.remove(network)
            }
        }

    fun install() {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        // 등록 한도 초과 등으로 실패해도 예약 작업으로 보내므로 앱을 죽이지 않는다.
        runCatching { manager.registerDefaultNetworkCallback(callback) }
            .onFailure { Log.w(TAG, "network callback failed: ${it.javaClass.simpleName}") }
    }

    private companion object {
        const val TAG = "ConnectivitySync"
    }
}
