package com.learnrun.core.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** 지금 인터넷을 쓸 수 있는지. 보관본을 "오프라인"으로 보일지 정할 때 쓴다(019 FR-024). */
fun interface NetworkAvailability {
    fun isOnline(): Boolean
}

/** 기본 네트워크가 인터넷 검증(VALIDATED)까지 마쳤을 때만 연결된 것으로 본다. 상태를 못 읽으면 연결된 것으로 둔다. */
class AndroidNetworkAvailability
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : NetworkAvailability {
        override fun isOnline(): Boolean {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val capabilities =
                try {
                    manager.getNetworkCapabilities(manager.activeNetwork)
                } catch (_: SecurityException) {
                    return true
                } ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
    }
